package com.university.proctoring.service;

import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.StudentPhoto;
import com.university.proctoring.entity.enums.MasterSheetValidationStatus;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.MasterSheetRecordRepository;
import com.university.proctoring.repository.StudentPhotoRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.security.AuthenticatedUser;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.util.StorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class StudentPhotoService {

    private static final long MAX_PHOTO_BYTES = 5L * 1024L * 1024L;
    // Extensible registry of decodable/storable student photo formats
    private static final Set<String> SUPPORTED_PHOTO_EXTENSIONS = Set.of(
            "jpg", "jpeg", "jpe", "jfif", "png", "webp", "gif", "bmp", "tif", "tiff", "avif"
    );
    // Recognized image extensions stripped consecutively during roll-number extraction (includes HEIC/HEIF for honest error reporting)
    private static final Set<String> KNOWN_IMAGE_EXTENSIONS = Set.of(
            "jpg", "jpeg", "jpe", "jfif", "png", "webp", "gif", "bmp", "tif", "tiff", "avif", "heic", "heif"
    );
    // Recognized image formats whose decoder is not installed on this JVM/host
    private static final Set<String> UNDECODABLE_RECOGNIZED_EXTENSIONS = Set.of("heic", "heif");

    private final StudentPhotoRepository studentPhotoRepository;
    private final StudentRepository studentRepository;
    private final MasterSheetAuthorizationService masterSheetAuthorizationService;
    private final MasterSheetRecordRepository masterSheetRecordRepository;
    private final StorageService storageService;

    public StudentPhotoService(
            StudentPhotoRepository studentPhotoRepository,
            StudentRepository studentRepository,
            MasterSheetAuthorizationService masterSheetAuthorizationService,
            MasterSheetRecordRepository masterSheetRecordRepository,
            StorageService storageService
    ) {
        this.studentPhotoRepository = studentPhotoRepository;
        this.studentRepository = studentRepository;
        this.masterSheetAuthorizationService = masterSheetAuthorizationService;
        this.masterSheetRecordRepository = masterSheetRecordRepository;
        this.storageService = storageService;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getPhotoStatusSummary(String search, String filter) {
        Optional<MasterSheetBatch> activeBatchOpt = masterSheetAuthorizationService.getAuthoritativeActiveBatch();
        Map<String, Object> resp = new LinkedHashMap<>();
        if (activeBatchOpt.isEmpty()) {
            resp.put("masterSheetActive", false);
            resp.put("totalStudents", 0);
            resp.put("uploadedCount", 0);
            resp.put("missingCount", 0);
            resp.put("students", List.of());
            return resp;
        }

        MasterSheetBatch batch = activeBatchOpt.get();
        List<Student> eligibleStudents = getActiveMasterSheetStudents(batch.getId());
        List<Long> studentIds = eligibleStudents.stream().map(Student::getId).toList();
        Map<Long, StudentPhoto> photoByStudentId = studentIds.isEmpty()
                ? Map.of()
                : studentPhotoRepository.findByStudentIdIn(studentIds).stream()
                    .collect(Collectors.toMap(p -> p.getStudent().getId(), p -> p, (a, b) -> a));

        int uploadedCount = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";
        String f = filter != null ? filter.trim().toUpperCase(Locale.ROOT) : "ALL";

        for (Student s : eligibleStudents) {
            StudentPhoto p = photoByStudentId.get(s.getId());
            boolean hasPhoto = p != null;
            if (hasPhoto) uploadedCount++;

            if ("UPLOADED".equals(f) && !hasPhoto) continue;
            if ("MISSING".equals(f) && hasPhoto) continue;
            if (!q.isEmpty()) {
                boolean matches = (s.getStudentCode() != null && s.getStudentCode().toLowerCase(Locale.ROOT).contains(q))
                        || (s.getFullName() != null && s.getFullName().toLowerCase(Locale.ROOT).contains(q))
                        || (s.getBranch() != null && s.getBranch().toLowerCase(Locale.ROOT).contains(q))
                        || (s.getDepartment() != null && s.getDepartment().toLowerCase(Locale.ROOT).contains(q));
                if (!matches) continue;
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("studentId", s.getId());
            row.put("studentCode", s.getStudentCode());
            row.put("fullName", s.getFullName());
            row.put("department", s.getDepartment());
            row.put("branch", s.getBranch());
            row.put("hasPhoto", hasPhoto);
            row.put("photoUrl", hasPhoto ? "/api/student-photos/" + s.getStudentCode() + "/image" : null);
            row.put("originalFilename", hasPhoto ? p.getOriginalFilename() : null);
            row.put("contentType", hasPhoto ? p.getContentType() : null);
            row.put("fileSizeBytes", hasPhoto ? p.getFileSizeBytes() : null);
            row.put("uploadedAt", hasPhoto ? p.getUploadedAt() : null);
            row.put("updatedAt", hasPhoto ? p.getUpdatedAt() : null);
            rows.add(row);
        }

        resp.put("masterSheetActive", true);
        resp.put("totalStudents", eligibleStudents.size());
        resp.put("uploadedCount", uploadedCount);
        resp.put("missingCount", Math.max(0, eligibleStudents.size() - uploadedCount));
        resp.put("students", rows);
        return resp;
    }

    @Transactional
    public Map<String, Object> bulkUploadPhotos(List<MultipartFile> files, boolean overwriteExisting) {
        if (files == null || files.isEmpty()) {
            throw new BadRequestException("Please select at least one student photograph to upload.");
        }
        MasterSheetBatch activeBatch = masterSheetAuthorizationService.getAuthoritativeActiveBatch()
                .orElseThrow(() -> new BadRequestException("No active Master Sheet is configured. Upload a Master Sheet first."));

        List<Student> activeStudents = getActiveMasterSheetStudents(activeBatch.getId());
        Map<String, Student> studentByNormalizedRoll = new HashMap<>();
        for (Student s : activeStudents) {
            String key = MasterSheetAuthorizationService.normalizeCode(s.getStudentCode());
            if (!key.isEmpty()) {
                studentByNormalizedRoll.put(key, s);
            }
        }

        Long adminId = SecurityUtils.getCurrentUser().map(AuthenticatedUser::adminId).orElse(null);

        int uploadedCount = 0;
        int replacedCount = 0;
        int skippedExistingCount = 0;
        int duplicateCount = 0;
        int unmatchedCount = 0;
        int invalidCount = 0;
        List<Map<String, Object>> results = new ArrayList<>();

        // Pass 1: Pre-parse every file and count normalized roll numbers across the ENTIRE batch
        // so duplicate roll numbers reject ALL conflicting files instead of arbitrarily keeping the first.
        record Candidate(
                MultipartFile file,
                String rawFilename,
                String baseName,
                String ext,
                String stem,
                String normalizedRoll,
                boolean normalizedDoubleExt,
                String preError
        ) {}

        List<Candidate> candidates = new ArrayList<>(files.size());
        Map<String, Integer> rollFrequency = new HashMap<>();

        for (MultipartFile file : files) {
            String rawFilename = file != null && file.getOriginalFilename() != null
                    ? file.getOriginalFilename().trim()
                    : "unknown";
            String baseName = extractBaseFilename(rawFilename);
            if (file == null || file.isEmpty()) {
                candidates.add(new Candidate(file, rawFilename, baseName, "", "", "", false, "File is empty."));
                continue;
            }
            if (file.getSize() > MAX_PHOTO_BYTES) {
                candidates.add(new Candidate(file, rawFilename, baseName, "", "", "", false, "File exceeds maximum allowed size (5 MB)."));
                continue;
            }
            String ext = extractExtension(baseName);
            ParsedStem parsed = parseRollStem(baseName);
            String normalizedRoll = MasterSheetAuthorizationService.normalizeCode(parsed.stem());
            if (!KNOWN_IMAGE_EXTENSIONS.contains(ext)) {
                candidates.add(new Candidate(file, rawFilename, baseName, ext, parsed.stem(), "", parsed.strippedRepeatedExt(),
                        "Unsupported file format '." + (ext.isEmpty() ? "none" : ext) + "'. Supported image formats: JPG, JPEG, JPE, JFIF, PNG, WebP, GIF, BMP, TIFF/TIF, AVIF."));
                continue;
            }
            if (UNDECODABLE_RECOGNIZED_EXTENSIONS.contains(ext)) {
                candidates.add(new Candidate(file, rawFilename, baseName, ext, parsed.stem(), normalizedRoll, parsed.strippedRepeatedExt(),
                        "Format '" + ext.toUpperCase(Locale.ROOT) + "' is recognized for roll number '" + parsed.stem()
                                + "', but the current server decoder does not support " + ext.toUpperCase(Locale.ROOT)
                                + ". Convert to JPG, PNG, WebP, GIF, BMP, TIFF, or AVIF."));
                continue;
            }
            if (normalizedRoll.isEmpty()) {
                candidates.add(new Candidate(file, rawFilename, baseName, ext, parsed.stem(), "", parsed.strippedRepeatedExt(),
                        "Filename must be the student's roll number (e.g., 240004.jpg)."));
                continue;
            }
            rollFrequency.merge(normalizedRoll, 1, Integer::sum);
            candidates.add(new Candidate(file, rawFilename, baseName, ext, parsed.stem(), normalizedRoll, parsed.strippedRepeatedExt(), null));
        }

        // Pass 2: Validate readability, reject ambiguous duplicates, match strictly against active Master Sheet
        for (Candidate c : candidates) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("filename", c.baseName());
            entry.put("relativePath", c.rawFilename());
            if (!c.stem().isEmpty()) {
                entry.put("studentCode", c.stem());
            }
            if (c.normalizedDoubleExt()) {
                entry.put("normalizedFromDoubleExtension", true);
            }

            if (c.preError() != null) {
                invalidCount++;
                entry.put("status", UNDECODABLE_RECOGNIZED_EXTENSIONS.contains(c.ext()) ? "UNSUPPORTED" : "INVALID");
                entry.put("message", c.preError());
                results.add(entry);
                continue;
            }

            if (rollFrequency.getOrDefault(c.normalizedRoll(), 0) > 1) {
                duplicateCount++;
                entry.put("status", "DUPLICATE");
                entry.put("message", "Multiple files map to roll number '" + c.stem() + "'. Select one file unambiguously and re-upload.");
                results.add(entry);
                continue;
            }

            Student matchedStudent = studentByNormalizedRoll.get(c.normalizedRoll());
            if (matchedStudent == null) {
                unmatchedCount++;
                entry.put("status", "UNMATCHED");
                entry.put("message", "Roll number '" + c.stem() + "' was not found in the active Master Sheet.");
                results.add(entry);
                continue;
            }

            entry.put("studentId", matchedStudent.getId());
            entry.put("studentCode", matchedStudent.getStudentCode());
            entry.put("studentName", matchedStudent.getFullName());

            byte[] bytes;
            try {
                bytes = c.file().getBytes();
            } catch (Exception ex) {
                invalidCount++;
                entry.put("status", "INVALID");
                entry.put("message", "Failed to read uploaded image.");
                results.add(entry);
                continue;
            }
            if (!isValidReadableImage(bytes, c.ext())) {
                invalidCount++;
                entry.put("status", "INVALID");
                entry.put("message", "File is not a valid or readable " + c.ext().toUpperCase(Locale.ROOT) + " image.");
                results.add(entry);
                continue;
            }

            Optional<StudentPhoto> existingOpt = studentPhotoRepository.findByStudentId(matchedStudent.getId());
            if (existingOpt.isPresent() && !overwriteExisting) {
                skippedExistingCount++;
                entry.put("status", "SKIPPED_EXISTING");
                entry.put("message", "Photo already exists for " + matchedStudent.getStudentCode() + ". Enable replacement to overwrite.");
                results.add(entry);
                continue;
            }

            try {
                StorageService.StoredFile stored = storageService.storePrivateStudentPhoto(c.file());
                String sha256 = StorageService.sha256Hex(bytes);
                String contentType = resolveImageContentType(c.ext());
                String normNote = c.normalizedDoubleExt() ? " (double image extension normalized)" : "";

                if (existingOpt.isPresent()) {
                    StudentPhoto existing = existingOpt.get();
                    String oldPath = existing.getStoragePath();
                    existing.setStudentCode(matchedStudent.getStudentCode());
                    existing.setStoragePath(stored.url());
                    existing.setOriginalFilename(c.baseName());
                    existing.setContentType(contentType);
                    existing.setFileSizeBytes(c.file().getSize());
                    existing.setSha256Hash(sha256);
                    existing.setUploadedByAdminId(adminId);
                    studentPhotoRepository.save(existing);
                    if (oldPath != null && !oldPath.equals(stored.url())) {
                        storageService.deletePrivateStudentPhoto(oldPath);
                    }
                    replacedCount++;
                    entry.put("status", "REPLACED");
                    entry.put("message", "Existing photo replaced for " + matchedStudent.getStudentCode() + normNote + ".");
                } else {
                    StudentPhoto photo = new StudentPhoto();
                    photo.setStudent(matchedStudent);
                    photo.setStudentCode(matchedStudent.getStudentCode());
                    photo.setStoragePath(stored.url());
                    photo.setOriginalFilename(c.baseName());
                    photo.setContentType(contentType);
                    photo.setFileSizeBytes(c.file().getSize());
                    photo.setSha256Hash(sha256);
                    photo.setUploadedByAdminId(adminId);
                    studentPhotoRepository.save(photo);
                    uploadedCount++;
                    entry.put("status", "UPLOADED");
                    entry.put("message", "Photo uploaded and mapped to " + matchedStudent.getStudentCode() + normNote + ".");
                }
            } catch (Exception ex) {
                invalidCount++;
                entry.put("status", "INVALID");
                entry.put("message", ex.getMessage() != null ? ex.getMessage() : "Failed to save image.");
            }
            results.add(entry);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalFiles", files.size());
        summary.put("uploadedCount", uploadedCount);
        summary.put("replacedCount", replacedCount);
        summary.put("skippedExistingCount", skippedExistingCount);
        summary.put("duplicateCount", duplicateCount);
        summary.put("unmatchedCount", unmatchedCount);
        summary.put("invalidCount", invalidCount);
        summary.put("results", results);
        return summary;
    }

    @Transactional
    public Map<String, Object> uploadOrReplaceSingle(String studentCode, MultipartFile file) {
        MasterSheetBatch activeBatch = masterSheetAuthorizationService.getAuthoritativeActiveBatch()
                .orElseThrow(() -> new BadRequestException("No active Master Sheet is configured."));
        String normalizedTarget = MasterSheetAuthorizationService.normalizeCode(studentCode);
        Student student = getActiveMasterSheetStudents(activeBatch.getId()).stream()
                .filter(s -> MasterSheetAuthorizationService.normalizeCode(s.getStudentCode()).equals(normalizedTarget))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Student roll number not found in active Master Sheet: " + studentCode));

        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Please choose an image file.");
        }
        String baseName = extractBaseFilename(file.getOriginalFilename() != null ? file.getOriginalFilename() : student.getStudentCode() + ".jpg");
        String ext = extractExtension(baseName);
        if (UNDECODABLE_RECOGNIZED_EXTENSIONS.contains(ext)) {
            throw new BadRequestException("Format '" + ext.toUpperCase(Locale.ROOT)
                    + "' is not supported by the current server decoder. Convert to JPG, PNG, WebP, GIF, BMP, TIFF, or AVIF.");
        }
        if (!SUPPORTED_PHOTO_EXTENSIONS.contains(ext)) {
            throw new BadRequestException("Unsupported format. Supported image formats: JPG, JPEG, JPE, JFIF, PNG, WebP, GIF, BMP, TIFF/TIF, AVIF.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception ex) {
            throw new BadRequestException("Failed to read uploaded image.");
        }
        if (!isValidReadableImage(bytes, ext)) {
            throw new BadRequestException("File is not a valid or readable " + ext.toUpperCase(Locale.ROOT) + " image.");
        }
        StorageService.StoredFile stored = storageService.storePrivateStudentPhoto(file);
        Long adminId = SecurityUtils.getCurrentUser().map(AuthenticatedUser::adminId).orElse(null);

        Optional<StudentPhoto> existingOpt = studentPhotoRepository.findByStudentId(student.getId());
        StudentPhoto entity;
        String oldPath = null;
        if (existingOpt.isPresent()) {
            entity = existingOpt.get();
            oldPath = entity.getStoragePath();
        } else {
            entity = new StudentPhoto();
            entity.setStudent(student);
        }
        entity.setStudentCode(student.getStudentCode());
        entity.setStoragePath(stored.url());
        entity.setOriginalFilename(baseName);
        entity.setContentType(resolveImageContentType(ext));
        entity.setFileSizeBytes(file.getSize());
        entity.setSha256Hash(StorageService.sha256Hex(bytes));
        entity.setUploadedByAdminId(adminId);
        studentPhotoRepository.save(entity);
        if (oldPath != null && !oldPath.equals(stored.url())) {
            storageService.deletePrivateStudentPhoto(oldPath);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("studentId", student.getId());
        res.put("studentCode", student.getStudentCode());
        res.put("fullName", student.getFullName());
        res.put("hasPhoto", true);
        res.put("replaced", existingOpt.isPresent());
        res.put("originalFilename", baseName);
        res.put("updatedAt", entity.getUpdatedAt());
        return res;
    }

    @Transactional
    public void deletePhoto(String studentCode) {
        String normalizedTarget = MasterSheetAuthorizationService.normalizeCode(studentCode);
        StudentPhoto photo = studentPhotoRepository.findByStudentCodeIgnoreCase(studentCode.trim())
                .or(() -> studentPhotoRepository.findAllWithStudent().stream()
                        .filter(p -> MasterSheetAuthorizationService.normalizeCode(p.getStudentCode()).equals(normalizedTarget))
                        .findFirst())
                .orElseThrow(() -> new ResourceNotFoundException("No photograph uploaded for roll number: " + studentCode));
        String storagePath = photo.getStoragePath();
        studentPhotoRepository.delete(photo);
        storageService.deletePrivateStudentPhoto(storagePath);
    }

    /**
     * Officer-only image retrieval. Never callable by students.
     */
    @Transactional(readOnly = true)
    public LoadedPhoto loadPhotoForOfficer(String studentCode) {
        SecurityUtils.assertOfficerOnly();
        String normalizedTarget = MasterSheetAuthorizationService.normalizeCode(studentCode);
        StudentPhoto photo = studentPhotoRepository.findByStudentCodeIgnoreCase(studentCode.trim())
                .or(() -> studentPhotoRepository.findAllWithStudent().stream()
                        .filter(p -> MasterSheetAuthorizationService.normalizeCode(p.getStudentCode()).equals(normalizedTarget))
                        .findFirst())
                .orElseThrow(() -> new ResourceNotFoundException("No official photograph found for roll number: " + studentCode));
        return readPhotoBytes(photo);
    }

    /**
     * Internal backend-only photo retrieval for verifying the authenticated student's own face.
     * Strictly cross-checks BOTH student ID AND normalized roll number against the stored record.
     * Never falls back to another student's photograph and never exposed via any student download endpoint.
     */
    @Transactional(readOnly = true)
    public Optional<LoadedPhoto> loadOfficialPhotoForStudentInternal(Long studentId) {
        if (studentId == null) return Optional.empty();
        Optional<Student> studentOpt = studentRepository.findById(studentId);
        if (studentOpt.isEmpty()) return Optional.empty();
        Student student = studentOpt.get();
        String expectedRoll = MasterSheetAuthorizationService.normalizeCode(student.getStudentCode());
        if (expectedRoll.isEmpty()) return Optional.empty();

        Optional<StudentPhoto> byId = studentPhotoRepository.findByStudentId(studentId);
        if (byId.isPresent()) {
            StudentPhoto photo = byId.get();
            String photoRoll = MasterSheetAuthorizationService.normalizeCode(photo.getStudentCode());
            if (!Objects.equals(photo.getStudent().getId(), studentId) || !expectedRoll.equals(photoRoll)) {
                return Optional.empty();
            }
            try {
                return Optional.of(readPhotoBytes(photo));
            } catch (Exception ex) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    @Transactional(readOnly = true)
    public Optional<String> getOfficialPhotoHash(Long studentId) {
        if (studentId == null) return Optional.empty();
        return studentPhotoRepository.findByStudentId(studentId)
                .map(StudentPhoto::getSha256Hash)
                .filter(h -> h != null && !h.isBlank());
    }

    @Transactional(readOnly = true)
    public boolean hasOfficialPhoto(Long studentId) {
        return studentPhotoRepository.findByStudentId(studentId)
                .map(p -> storageService.resolvePrivateStudentPhotoPath(p.getStoragePath()) != null)
                .orElse(false);
    }

    private LoadedPhoto readPhotoBytes(StudentPhoto photo) {
        Path path = storageService.resolvePrivateStudentPhotoPath(photo.getStoragePath());
        if (path == null || !Files.exists(path)) {
            throw new ResourceNotFoundException("Official photo file is missing from secure storage.");
        }
        try {
            byte[] bytes = Files.readAllBytes(path);
            return new LoadedPhoto(
                    bytes,
                    photo.getContentType(),
                    photo.getOriginalFilename(),
                    photo.getId(),
                    photo.getStudentCode(),
                    photo.getSha256Hash()
            );
        } catch (Exception ex) {
            throw new ResourceNotFoundException("Unable to read stored official photograph.");
        }
    }

    private List<Student> getActiveMasterSheetStudents(Long batchId) {
        List<MasterSheetRecord> validRecords = masterSheetRecordRepository
                .findByBatchIdAndValidationStatusOrderByRowNumberAsc(batchId, MasterSheetValidationStatus.VALID);
        Set<String> validCodes = validRecords.stream()
                .map(r -> MasterSheetAuthorizationService.normalizeCode(r.getStudentCode()))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        return studentRepository.findAll().stream()
                .filter(s -> Boolean.TRUE.equals(s.getActive())
                        && Objects.equals(s.getMasterSheetBatchId(), batchId)
                        && validCodes.contains(MasterSheetAuthorizationService.normalizeCode(s.getStudentCode())))
                .sorted(Comparator.comparing(s -> s.getStudentCode() != null ? s.getStudentCode() : ""))
                .toList();
    }

    private static String extractBaseFilename(String raw) {
        String normalized = raw.replace('\\', '/');
        int idx = normalized.lastIndexOf('/');
        return idx >= 0 ? normalized.substring(idx + 1).trim() : normalized.trim();
    }

    private static String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot >= filename.length() - 1) return "";
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT).trim();
    }

    private static String extractFilenameStem(String filename) {
        return parseRollStem(filename).stem();
    }

    private record ParsedStem(String stem, boolean strippedRepeatedExt) {}

    /**
     * Extract roll number stem from image filename, trimming whitespace and stripping
     * ALL consecutive trailing recognized image extensions (case-insensitively):
     *   "240004.jpg"         -> "240004"
     *   "240005.jpg.jpeg"    -> "240005"
     *   "240006.PNG"         -> "240006"
     *   "240008.tiff"        -> "240008"
     *   "240009.heic"        -> "240009"
     *   "240010.jpg.jpg.png" -> "240010"
     * Never modifies non-extension suffixes or performs fuzzy/name matching.
     */
    static ParsedStem parseRollStem(String filename) {
        String working = filename != null ? filename.trim() : "";
        int dot = working.lastIndexOf('.');
        if (dot <= 0) {
            return new ParsedStem(working.trim(), false);
        }
        String firstExt = working.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
        if (!KNOWN_IMAGE_EXTENSIONS.contains(firstExt)) {
            return new ParsedStem(working.substring(0, dot).trim(), false);
        }
        String stem = working.substring(0, dot).trim();
        boolean strippedExtra = false;
        while (true) {
            int prevDot = stem.lastIndexOf('.');
            if (prevDot <= 0 || prevDot >= stem.length() - 1) {
                break;
            }
            String innerExt = stem.substring(prevDot + 1).trim().toLowerCase(Locale.ROOT);
            if (!KNOWN_IMAGE_EXTENSIONS.contains(innerExt)) {
                break;
            }
            stem = stem.substring(0, prevDot).trim();
            strippedExtra = true;
        }
        return new ParsedStem(stem.trim(), strippedExtra);
    }

    private static boolean isValidReadableImage(byte[] bytes, String ext) {
        if (bytes == null || bytes.length < 12) return false;
        String lowerExt = ext.toLowerCase(Locale.ROOT);
        if (!StorageService.hasValidPhotoImageSignature(bytes, lowerExt)) {
            return false;
        }
        // WebP and AVIF are validated by container magic header above (JVM ImageIO lacks default WebP/AVIF plugins;
        // Python Pillow 13 decodes both natively during face verification).
        if ("webp".equals(lowerExt) || "avif".equals(lowerExt)) {
            return true;
        }
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
            return img != null && img.getWidth() > 0 && img.getHeight() > 0;
        } catch (Exception ex) {
            return false;
        }
    }

    private static String resolveImageContentType(String ext) {
        return switch (ext.toLowerCase(Locale.ROOT)) {
            case "png" -> "image/png";
            case "webp" -> "image/webp";
            case "gif" -> "image/gif";
            case "bmp" -> "image/bmp";
            case "tif", "tiff" -> "image/tiff";
            case "avif" -> "image/avif";
            default -> "image/jpeg";
        };
    }

    public record LoadedPhoto(
            byte[] bytes,
            String contentType,
            String originalFilename,
            Long photoId,
            String studentCode,
            String sha256Hash
    ) {}
}
