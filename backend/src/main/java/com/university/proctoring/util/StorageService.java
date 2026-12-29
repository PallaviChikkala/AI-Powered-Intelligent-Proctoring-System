package com.university.proctoring.util;

import com.university.proctoring.exception.BadRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Service
public class StorageService {

    public enum FileDeleteResult { DELETED, MISSING, FAILED }

    private static final Pattern ATTEMPT_IN_FILENAME = Pattern.compile("_att(\\d+)(?:_|\\.)");

    private static final Set<String> ALLOWED_IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "webp");
    private static final Set<String> ALLOWED_IMAGE_CONTENT_TYPES = Set.of("image/png", "image/jpeg", "image/jpg", "image/webp");
    private static final long MAX_QUESTION_IMAGE_BYTES = 5L * 1024L * 1024L; // 5 MB
    private static final Set<String> ALLOWED_DOC_EXTENSIONS = Set.of("pdf", "doc", "docx", "txt", "xlsx", "xls");

    @Value("${app.storage.provider:LOCAL}")
    private String provider;

    @Value("${app.storage.local-dir:uploads}")
    private String localDir;

    @Value("${app.storage.scan-fallback-dirs:true}")
    private boolean scanFallbackDirs;

    public record StoredFile(String url, String provider, String originalFilename) {}

    public StoredFile storeImage(MultipartFile file, String folder) {
        return storeWithAllowlist(file, folder, ALLOWED_IMAGE_EXTENSIONS,
                "Only PNG, JPG, JPEG, or WEBP image files are permitted.");
    }

    public StoredFile storeQuestionImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Question image file cannot be empty.");
        }
        if (file.getSize() > MAX_QUESTION_IMAGE_BYTES) {
            throw new BadRequestException("Question image must be 5 MB or smaller.");
        }
        String contentType = file.getContentType() != null ? file.getContentType().toLowerCase().trim() : "";
        if (!contentType.isEmpty() && !ALLOWED_IMAGE_CONTENT_TYPES.contains(contentType)) {
            throw new BadRequestException("Only PNG, JPG, JPEG, or WEBP image files are permitted.");
        }
        try {
            byte[] bytes = file.getBytes();
            if (!hasValidImageSignature(bytes)) {
                throw new BadRequestException("Invalid image content. Only real PNG, JPG, JPEG, or WEBP images are permitted.");
            }
        } catch (IOException ex) {
            throw new BadRequestException("Failed to read uploaded image: " + ex.getMessage());
        }
        return storeWithAllowlist(file, "question-images", ALLOWED_IMAGE_EXTENSIONS,
                "Only PNG, JPG, JPEG, or WEBP image files are permitted.");
    }

    public StoredFile storeGeneratedQuestionImageBytes(byte[] bytes, String originalFilename) {
        if (bytes == null || bytes.length == 0) {
            throw new BadRequestException("Generated diagram image cannot be empty.");
        }
        if (bytes.length > MAX_QUESTION_IMAGE_BYTES) {
            throw new BadRequestException("Generated diagram image exceeds maximum allowed size (5 MB).");
        }
        if (!hasValidImageSignature(bytes)) {
            throw new BadRequestException("Generated diagram content is not a valid PNG, JPG, or WebP image.");
        }
        String cleanName = (originalFilename != null && !originalFilename.isBlank())
                ? originalFilename.replaceAll("[^a-zA-Z0-9._-]", "_")
                : "ai_diagram.png";
        String ext = cleanName.contains(".")
                ? cleanName.substring(cleanName.lastIndexOf('.') + 1).toLowerCase()
                : "png";
        if (!ALLOWED_IMAGE_EXTENSIONS.contains(ext)) {
            ext = "png";
            cleanName = cleanName + ".png";
        }
        String storedName = UUID.randomUUID() + "." + ext;
        try {
            Path base = Paths.get(localDir).toAbsolutePath().normalize();
            Path targetDir = base.resolve("question-images").normalize();
            Files.createDirectories(targetDir);
            Path targetFile = targetDir.resolve(storedName).normalize();
            if (!targetFile.startsWith(targetDir)) {
                throw new BadRequestException("Invalid storage destination.");
            }
            Files.write(targetFile, bytes);
            String publicUrl = "/uploads/question-images/" + storedName;
            return new StoredFile(publicUrl, provider, cleanName);
        } catch (IOException ex) {
            throw new BadRequestException("Failed to store generated diagram image: " + ex.getMessage());
        }
    }

    public StoredFile storeOptionImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Option image file cannot be empty.");
        }
        if (file.getSize() > MAX_QUESTION_IMAGE_BYTES) {
            throw new BadRequestException("Option image exceeds maximum allowed size (5 MB).");
        }
        try {
            byte[] bytes = file.getBytes();
            if (!hasValidImageSignature(bytes)) {
                throw new BadRequestException("Invalid image content. Only real PNG, JPG, JPEG, or WEBP images are permitted.");
            }
            return storeOptionImageBytes(bytes, file.getOriginalFilename());
        } catch (IOException ex) {
            throw new BadRequestException("Failed to read uploaded option image: " + ex.getMessage());
        }
    }

    public StoredFile storeOptionImageBytes(byte[] bytes, String originalFilename) {
        if (bytes == null || bytes.length == 0) {
            throw new BadRequestException("Option image cannot be empty.");
        }
        if (bytes.length > MAX_QUESTION_IMAGE_BYTES) {
            throw new BadRequestException("Option image exceeds maximum allowed size (5 MB).");
        }
        if (!hasValidImageSignature(bytes)) {
            throw new BadRequestException("Option image content is not a valid PNG, JPG, or WebP image.");
        }
        String cleanName = (originalFilename != null && !originalFilename.isBlank())
                ? originalFilename.replaceAll("[^a-zA-Z0-9._-]", "_")
                : "option_image.png";
        String ext = cleanName.contains(".")
                ? cleanName.substring(cleanName.lastIndexOf('.') + 1).toLowerCase()
                : "png";
        if (!ALLOWED_IMAGE_EXTENSIONS.contains(ext)) {
            ext = "png";
            cleanName = cleanName + ".png";
        }
        String storedName = UUID.randomUUID() + "." + ext;
        try {
            Path base = Paths.get(localDir).toAbsolutePath().normalize();
            Path targetDir = base.resolve("question-options").normalize();
            Files.createDirectories(targetDir);
            Path targetFile = targetDir.resolve(storedName).normalize();
            if (!targetFile.startsWith(targetDir)) {
                throw new BadRequestException("Invalid storage destination.");
            }
            Files.write(targetFile, bytes);
            String publicUrl = "/uploads/question-options/" + storedName;
            return new StoredFile(publicUrl, provider, cleanName);
        } catch (IOException ex) {
            throw new BadRequestException("Failed to store option image: " + ex.getMessage());
        }
    }

    public String detectImageContentType(Path path) {
        if (path == null) return "application/octet-stream";
        String name = path.getFileName() != null ? path.getFileName().toString().toLowerCase() : "";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".webp")) return "image/webp";
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        return "application/octet-stream";
    }

    private boolean hasValidImageSignature(byte[] b) {
        if (b == null || b.length < 12) return false;
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return true;
        }
        // JPEG: FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return true;
        }
        // WebP: RIFF....WEBP
        return b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
    }

    public StoredFile storeDocument(MultipartFile file, String folder) {
        return storeWithAllowlist(file, folder, ALLOWED_DOC_EXTENSIONS,
                "Only PDF, DOC, DOCX, XLSX, XLS, or TXT files are permitted.");
    }

    public StoredFile storeImageBytes(byte[] bytes, String folder, String filenameHint) {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        String safeFolder = folder.replaceAll("[^a-zA-Z0-9_-]", "");
        String cleanHint = (filenameHint != null ? filenameHint : "evidence.jpg")
                .replaceAll("[^a-zA-Z0-9._-]", "_");
        if (!cleanHint.contains(".")) {
            cleanHint = cleanHint + ".jpg";
        }
        String ext = cleanHint.substring(cleanHint.lastIndexOf('.') + 1).toLowerCase();
        if (!ALLOWED_IMAGE_EXTENSIONS.contains(ext)) {
            cleanHint = cleanHint + ".jpg";
        }
        String storedName = UUID.randomUUID().toString().substring(0, 8) + "_" + cleanHint;
        try {
            Path base = Paths.get(localDir).toAbsolutePath().normalize();
            Path targetDir = base.resolve(safeFolder).normalize();
            Files.createDirectories(targetDir);
            Path targetFile = targetDir.resolve(storedName).normalize();
            if (!targetFile.startsWith(targetDir)) {
                return null;
            }
            Files.write(targetFile, bytes);
            String publicUrl = "/uploads/" + safeFolder + "/" + storedName;
            return new StoredFile(publicUrl, provider, storedName);
        } catch (IOException ex) {
            return null;
        }
    }

    private List<Path> getUploadBases() {
        Set<Path> unique = new LinkedHashSet<>();
        unique.add(Paths.get(localDir).toAbsolutePath().normalize());
        if (scanFallbackDirs) {
            unique.add(Paths.get("uploads").toAbsolutePath().normalize());
            unique.add(Paths.get("backend", "uploads").toAbsolutePath().normalize());
            unique.add(Paths.get("..", "uploads").toAbsolutePath().normalize());
        }
        return List.copyOf(unique);
    }

    public Path resolveLocalPath(String url) {
        if (url == null || !url.startsWith("/uploads/")) {
            return null;
        }
        String relative = url.substring("/uploads/".length()).replace('\\', '/');
        if (relative.contains("..")) {
            return null;
        }
        // Check configured localDir plus common repo-root/backend fallback directories
        // so evidence written before path unification remains resolvable.
        for (Path base : getUploadBases()) {
            Path target = base.resolve(relative).normalize();
            if (target.startsWith(base) && Files.exists(target)) {
                return target;
            }
        }
        Path defaultBase = Paths.get(localDir).toAbsolutePath().normalize();
        Path fallback = defaultBase.resolve(relative).normalize();
        return fallback.startsWith(defaultBase) ? fallback : null;
    }

    public boolean evidenceFileExists(String url) {
        if (url == null || !url.startsWith("/uploads/")) {
            return false;
        }
        String relative = url.substring("/uploads/".length()).replace('\\', '/');
        if (relative.contains("..") || relative.isBlank()) {
            return false;
        }
        for (Path base : getUploadBases()) {
            Path target = base.resolve(relative).normalize();
            if (target.startsWith(base) && Files.isRegularFile(target)) {
                return true;
            }
        }
        return false;
    }

    public List<String> getEvidenceDirectories() {
        List<String> dirs = new java.util.ArrayList<>();
        for (Path base : getUploadBases()) {
            Path evidenceDir = base.resolve("evidence").normalize();
            if (evidenceDir.startsWith(base) && Files.isDirectory(evidenceDir)) {
                dirs.add(evidenceDir.toString());
            }
        }
        return dirs;
    }

    public int countAllOrphanEvidenceFiles(Set<String> preservedFilenames) {
        int count = 0;
        Set<String> safePreserved = preservedFilenames != null ? preservedFilenames : Set.of();
        for (Path base : getUploadBases()) {
            Path evidenceDir = base.resolve("evidence").normalize();
            if (!evidenceDir.startsWith(base) || !Files.isDirectory(evidenceDir)) {
                continue;
            }
            try (Stream<Path> stream = Files.list(evidenceDir)) {
                for (Path file : stream.filter(Files::isRegularFile).toList()) {
                    if (!safePreserved.contains(file.getFileName().toString())) {
                        count++;
                    }
                }
            } catch (IOException ignored) {
            }
        }
        return count;
    }

    public int countAttemptOrphanEvidenceFiles(Set<Long> attemptIds, Set<String> preservedFilenames) {
        if (attemptIds == null || attemptIds.isEmpty()) {
            return 0;
        }
        int count = 0;
        Set<String> safePreserved = preservedFilenames != null ? preservedFilenames : Set.of();
        for (Path base : getUploadBases()) {
            Path evidenceDir = base.resolve("evidence").normalize();
            if (!evidenceDir.startsWith(base) || !Files.isDirectory(evidenceDir)) {
                continue;
            }
            try (Stream<Path> stream = Files.list(evidenceDir)) {
                for (Path file : stream.filter(Files::isRegularFile).toList()) {
                    String name = file.getFileName().toString();
                    if (safePreserved.contains(name)) {
                        continue;
                    }
                    Matcher m = ATTEMPT_IN_FILENAME.matcher(name);
                    if (!m.find()) {
                        continue;
                    }
                    try {
                        if (attemptIds.contains(Long.parseLong(m.group(1)))) {
                            count++;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            } catch (IOException ignored) {
            }
        }
        return count;
    }

    public FileDeleteResult deleteEvidenceFileWithResult(String url) {
        if (url == null || !url.startsWith("/uploads/")) {
            return FileDeleteResult.MISSING;
        }
        String relative = url.substring("/uploads/".length()).replace('\\', '/');
        if (relative.contains("..") || relative.isBlank()) {
            return FileDeleteResult.FAILED;
        }
        boolean deletedAny = false;
        boolean failedAny = false;
        for (Path base : getUploadBases()) {
            try {
                Path target = base.resolve(relative).normalize();
                if (target.startsWith(base) && Files.exists(target)) {
                    boolean deleted = Files.deleteIfExists(target);
                    if (Files.exists(target)) {
                        failedAny = true;
                    } else if (deleted) {
                        deletedAny = true;
                    }
                }
            } catch (IOException ex) {
                failedAny = true;
            }
        }
        if (failedAny) {
            return FileDeleteResult.FAILED;
        }
        return deletedAny ? FileDeleteResult.DELETED : FileDeleteResult.MISSING;
    }

    public boolean deleteLocalFileIfPresent(String url) {
        return deleteEvidenceFileWithResult(url) == FileDeleteResult.DELETED;
    }

    /**
     * Deletes orphaned regular files directly inside every supported "<base>/evidence" directory.
     * Never touches question-images, id-cards, or documents.
     */
    public Map<String, Integer> purgeAllOrphanEvidenceFiles(Set<String> preservedFilenames) {
        int deleted = 0;
        int failed = 0;
        Set<String> safePreserved = preservedFilenames != null ? preservedFilenames : Set.of();
        for (Path base : getUploadBases()) {
            Path evidenceDir = base.resolve("evidence").normalize();
            if (!evidenceDir.startsWith(base) || !Files.isDirectory(evidenceDir)) {
                continue;
            }
            try (Stream<Path> stream = Files.list(evidenceDir)) {
                List<Path> files = stream.filter(Files::isRegularFile).toList();
                for (Path file : files) {
                    String name = file.getFileName().toString();
                    if (safePreserved.contains(name)) {
                        continue;
                    }
                    try {
                        boolean removed = Files.deleteIfExists(file);
                        if (Files.exists(file)) {
                            failed++;
                        } else if (removed) {
                            deleted++;
                        }
                    } catch (IOException ex) {
                        failed++;
                    }
                }
            } catch (IOException ex) {
                failed++;
            }
        }
        Map<String, Integer> stats = new LinkedHashMap<>();
        stats.put("deleted", deleted);
        stats.put("failed", failed);
        return stats;
    }

    /**
     * Deletes orphaned evidence files inside "<base>/evidence" whose filename references
     * one of the given attemptIds (e.g., "_att12_" or "_att12."), skipping preservedFilenames.
     */
    public Map<String, Integer> purgeAttemptEvidenceFiles(Set<Long> attemptIds, Set<String> preservedFilenames) {
        int deleted = 0;
        int failed = 0;
        if (attemptIds == null || attemptIds.isEmpty()) {
            Map<String, Integer> empty = new LinkedHashMap<>();
            empty.put("deleted", 0);
            empty.put("failed", 0);
            return empty;
        }
        Set<String> safePreserved = preservedFilenames != null ? preservedFilenames : Set.of();
        for (Path base : getUploadBases()) {
            Path evidenceDir = base.resolve("evidence").normalize();
            if (!evidenceDir.startsWith(base) || !Files.isDirectory(evidenceDir)) {
                continue;
            }
            try (Stream<Path> stream = Files.list(evidenceDir)) {
                List<Path> files = stream.filter(Files::isRegularFile).toList();
                for (Path file : files) {
                    String name = file.getFileName().toString();
                    if (safePreserved.contains(name)) {
                        continue;
                    }
                    Matcher m = ATTEMPT_IN_FILENAME.matcher(name);
                    if (!m.find()) {
                        continue;
                    }
                    long fileAttemptId;
                    try {
                        fileAttemptId = Long.parseLong(m.group(1));
                    } catch (NumberFormatException ignored) {
                        continue;
                    }
                    if (!attemptIds.contains(fileAttemptId)) {
                        continue;
                    }
                    try {
                        boolean removed = Files.deleteIfExists(file);
                        if (Files.exists(file)) {
                            failed++;
                        } else if (removed) {
                            deleted++;
                        }
                    } catch (IOException ex) {
                        failed++;
                    }
                }
            } catch (IOException ex) {
                failed++;
            }
        }
        Map<String, Integer> stats = new LinkedHashMap<>();
        stats.put("deleted", deleted);
        stats.put("failed", failed);
        return stats;
    }

    private StoredFile storeWithAllowlist(
            MultipartFile file,
            String folder,
            Set<String> allowedExtensions,
            String errorMessage
    ) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Uploaded file cannot be empty.");
        }
        String cleanOriginal = StringUtils.cleanPath(
                file.getOriginalFilename() != null ? file.getOriginalFilename() : "file"
        );
        if (cleanOriginal.contains("..")) {
            throw new BadRequestException("Invalid file path detected.");
        }

        String ext = "";
        int dotIdx = cleanOriginal.lastIndexOf('.');
        if (dotIdx >= 0 && dotIdx < cleanOriginal.length() - 1) {
            ext = cleanOriginal.substring(dotIdx + 1).toLowerCase();
        }
        if (!allowedExtensions.contains(ext)) {
            throw new BadRequestException(errorMessage);
        }

        String safeFolder = folder.replaceAll("[^a-zA-Z0-9_-]", "");
        String storedName = UUID.randomUUID() + "." + ext;

        try {
            Path base = Paths.get(localDir).toAbsolutePath().normalize();
            Path targetDir = base.resolve(safeFolder).normalize();
            Files.createDirectories(targetDir);
            Path targetFile = targetDir.resolve(storedName).normalize();
            if (!targetFile.startsWith(targetDir)) {
                throw new BadRequestException("Invalid storage destination.");
            }
            Files.copy(file.getInputStream(), targetFile, StandardCopyOption.REPLACE_EXISTING);
            String publicUrl = "/uploads/" + safeFolder + "/" + storedName;
            return new StoredFile(publicUrl, provider, cleanOriginal);
        } catch (IOException ex) {
            throw new BadRequestException("Failed to store uploaded file: " + ex.getMessage());
        }
    }
}
