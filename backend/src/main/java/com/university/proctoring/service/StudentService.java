package com.university.proctoring.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.dto.StudentDto;
import com.university.proctoring.entity.IdVerification;
import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExamResultRepository;
import com.university.proctoring.repository.IdVerificationRepository;
import com.university.proctoring.repository.MasterSheetRecordRepository;
import com.university.proctoring.repository.ScreenShareSessionRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.repository.ViolationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class StudentService {

    private final StudentRepository studentRepository;
    private final IdVerificationRepository idVerificationRepository;
    private final UserAccountRepository userAccountRepository;
    private final MasterSheetAuthorizationService masterSheetAuthService;
    private final MasterSheetRecordRepository masterSheetRecordRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final ExamResultRepository examResultRepository;
    private final ViolationRepository violationRepository;
    private final ScreenShareSessionRepository screenShareSessionRepository;
    private final ObjectMapper objectMapper;

    public StudentService(
            StudentRepository studentRepository,
            IdVerificationRepository idVerificationRepository,
            UserAccountRepository userAccountRepository,
            MasterSheetAuthorizationService masterSheetAuthService,
            MasterSheetRecordRepository masterSheetRecordRepository,
            ExamAttemptRepository examAttemptRepository,
            ExamResultRepository examResultRepository,
            ViolationRepository violationRepository,
            ScreenShareSessionRepository screenShareSessionRepository,
            ObjectMapper objectMapper
    ) {
        this.studentRepository = studentRepository;
        this.idVerificationRepository = idVerificationRepository;
        this.userAccountRepository = userAccountRepository;
        this.masterSheetAuthService = masterSheetAuthService;
        this.masterSheetRecordRepository = masterSheetRecordRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.examResultRepository = examResultRepository;
        this.violationRepository = violationRepository;
        this.screenShareSessionRepository = screenShareSessionRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<StudentDto.Response> search(String search, String department, Integer yearOfStudy, Boolean active) {
        return search(search, department, yearOfStudy, active, true);
    }

    @Transactional(readOnly = true)
    public List<StudentDto.Response> search(String search, String department, Integer yearOfStudy, Boolean active, boolean activeBatchOnly) {
        String normalizedSearch = (search != null && !search.isBlank()) ? search.trim() : null;
        String normalizedDept = (department != null && !department.isBlank() && !"ALL".equalsIgnoreCase(department))
                ? department.trim() : null;
        List<Student> matched = studentRepository.searchStudents(normalizedSearch, normalizedDept, yearOfStudy, active);
        if (activeBatchOnly) {
            Long activeBatchId = masterSheetAuthService.getAuthoritativeActiveBatchId().orElse(null);
            if (activeBatchId == null) {
                return List.of();
            }
            java.util.Set<String> validRolls = masterSheetAuthService.getNormalizedActiveRollNumbers();
            matched = matched.stream()
                    .filter(s -> java.util.Objects.equals(s.getMasterSheetBatchId(), activeBatchId)
                            && Boolean.TRUE.equals(s.getActive())
                            && validRolls.contains(MasterSheetAuthorizationService.normalizeCode(s.getStudentCode())))
                    .toList();
        }
        return toDtosBulk(matched);
    }

    @Transactional(readOnly = true)
    public StudentDto.Response getById(Long id) {
        return toDto(findEntity(id));
    }

    public Student findEntity(Long id) {
        return studentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + id));
    }

    @Transactional
    public StudentDto.Response create(StudentDto.CreateOrUpdateRequest req) {
        if (studentRepository.existsByStudentCode(req.getStudentCode().trim())) {
            throw new ConflictException("Student code already exists: " + req.getStudentCode());
        }
        if (studentRepository.existsByEmail(req.getEmail().trim())) {
            throw new ConflictException("Email already exists: " + req.getEmail());
        }
        Student student = new Student();
        applyRequest(student, req);
        return toDto(studentRepository.save(student));
    }

    @Transactional
    public StudentDto.Response update(Long id, StudentDto.CreateOrUpdateRequest req) {
        Student student = findEntity(id);
        if (!student.getStudentCode().equalsIgnoreCase(req.getStudentCode().trim())
                && studentRepository.existsByStudentCode(req.getStudentCode().trim())) {
            throw new ConflictException("Student code already exists: " + req.getStudentCode());
        }
        if (!student.getEmail().equalsIgnoreCase(req.getEmail().trim())
                && studentRepository.existsByEmail(req.getEmail().trim())) {
            throw new ConflictException("Email already exists: " + req.getEmail());
        }
        applyRequest(student, req);
        return toDto(studentRepository.save(student));
    }

    @Transactional
    public StudentDto.Response setActiveStatus(Long id, boolean active) {
        Student student = findEntity(id);
        student.setActive(active);
        Student saved = studentRepository.save(student);
        userAccountRepository.findByStudentId(saved.getId())
                .or(() -> userAccountRepository.findByEmailIgnoreCase(saved.getEmail()))
                .ifPresent(acc -> {
                    if ("STUDENT".equals(acc.getRole())) {
                        acc.setActive(active);
                        userAccountRepository.save(acc);
                    }
                });
        return toDto(saved);
    }

    @Transactional
    public void delete(Long id) {
        Student student = findEntity(id);
        boolean hasHistory = examAttemptRepository.existsByStudentId(id)
                || examResultRepository.existsByStudentId(id)
                || violationRepository.existsByStudentId(id)
                || idVerificationRepository.existsByStudentId(id)
                || screenShareSessionRepository.existsByStudentId(id);
        if (hasHistory) {
            throw new ConflictException(
                "Cannot permanently delete student " + student.getStudentCode()
                    + " because historical examination, result, verification, or violation records exist. Deactivate the student instead to revoke login access while preserving history."
            );
        }
        userAccountRepository.findByStudentId(id).ifPresent(acc -> {
            if ("STUDENT".equals(acc.getRole())) {
                userAccountRepository.delete(acc);
            }
        });
        studentRepository.delete(student);
    }

    @Transactional
    public Map<String, Object> bulkImportCsv(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("CSV file is empty.");
        }
        int imported = 0;
        int skipped = 0;
        List<String> errors = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            int lineNum = 0;
            while ((line = reader.readLine()) != null) {
                lineNum++;
                if (line.isBlank()) continue;
                String[] parts = line.split(",");
                if (lineNum == 1 && parts[0].toLowerCase().contains("student")) {
                    continue; // header row
                }
                if (parts.length < 6) {
                    skipped++;
                    errors.add("Line " + lineNum + ": expected at least 6 columns (studentCode,fullName,email,department,branch,yearOfStudy[,phone,cgpa])");
                    continue;
                }
                String code = parts[0].trim();
                String name = parts[1].trim();
                String email = parts[2].trim();
                String dept = parts[3].trim();
                String branch = parts[4].trim();
                String yearStr = parts[5].trim();
                if (code.isEmpty() || name.isEmpty() || email.isEmpty()) {
                    skipped++;
                    errors.add("Line " + lineNum + ": missing required fields.");
                    continue;
                }
                if (studentRepository.existsByStudentCode(code) || studentRepository.existsByEmail(email)) {
                    skipped++;
                    errors.add("Line " + lineNum + ": duplicate code or email (" + code + ").");
                    continue;
                }
                Student s = new Student();
                s.setStudentCode(code);
                s.setFullName(name);
                s.setEmail(email);
                s.setDepartment(dept);
                s.setBranch(branch);
                s.setYearOfStudy(Integer.parseInt(yearStr));
                if (parts.length > 6 && !parts[6].trim().isEmpty()) {
                    s.setPhone(parts[6].trim());
                }
                if (parts.length > 7 && !parts[7].trim().isEmpty()) {
                    s.setCgpa(new BigDecimal(parts[7].trim()));
                }
                s.setActive(true);
                studentRepository.save(s);
                imported++;
            }
        } catch (Exception ex) {
            throw new BadRequestException("CSV import failed: " + ex.getMessage());
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("importedCount", imported);
        summary.put("skippedCount", skipped);
        summary.put("errors", errors);
        return summary;
    }

    private void applyRequest(Student s, StudentDto.CreateOrUpdateRequest req) {
        s.setStudentCode(req.getStudentCode().trim());
        s.setSerialNumber(req.getSerialNumber() != null ? req.getSerialNumber().trim() : null);
        s.setFullName(req.getFullName().trim());
        s.setEmail(req.getEmail().trim().toLowerCase());
        s.setPhone(req.getPhone() != null && !req.getPhone().isBlank() ? req.getPhone().trim() : null);
        s.setDepartment(req.getDepartment() != null && !req.getDepartment().isBlank() ? req.getDepartment().trim() : null);
        s.setBranch(req.getBranch() != null && !req.getBranch().isBlank() ? req.getBranch().trim() : null);
        s.setYearOfStudy(req.getYearOfStudy());
        s.setCgpa(req.getCgpa());
        s.setActiveBacklogs(req.getActiveBacklogs());
        s.setBacklogsHistory(req.getBacklogsHistory() != null && !req.getBacklogsHistory().isBlank() ? req.getBacklogsHistory().trim() : null);
        s.setGraduationBatch(req.getGraduationBatch() != null && !req.getGraduationBatch().isBlank() ? req.getGraduationBatch().trim() : null);
        s.setTenthScore(req.getTenthScore() != null && !req.getTenthScore().isBlank() ? req.getTenthScore().trim() : null);
        s.setTwelfthScore(req.getTwelfthScore() != null && !req.getTwelfthScore().isBlank() ? req.getTwelfthScore().trim() : null);
        if (req.getGender() != null && !req.getGender().isBlank()) {
            s.setGender(req.getGender().trim());
        } else {
            s.setGender(null);
        }
        if (req.getPwd() != null) {
            s.setPwd(req.getPwd());
        }
        if (req.getActive() != null) {
            s.setActive(req.getActive());
        }
    }

    @Transactional(readOnly = true)
    public List<String> listDistinctBranches() {
        Long activeBatchId = masterSheetAuthService.getAuthoritativeActiveBatch()
                .map(MasterSheetBatch::getId)
                .orElse(null);
        if (activeBatchId == null) {
            return List.of();
        }
        return deduplicateIgnoreCase(studentRepository.findDistinctBranchesInBatch(activeBatchId));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getEligibilityOptions() {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        MasterSheetBatch activeBatch = masterSheetAuthService.getAuthoritativeActiveBatch().orElse(null);
        if (activeBatch == null) {
            out.put("activeBatchId", null);
            out.put("activeBatchName", null);
            out.put("activeBatchActivatedAt", null);
            out.put("totalActiveStudents", 0L);
            out.put("branches", List.of());
            out.put("departments", List.of());
            out.put("graduationBatches", List.of());
            out.put("genders", List.of());
            return out;
        }
        Long batchId = activeBatch.getId();
        out.put("activeBatchId", batchId);
        out.put("activeBatchName", activeBatch.getBatchName());
        out.put("activeBatchActivatedAt", activeBatch.getActivatedAt());
        out.put("totalActiveStudents", masterSheetAuthService.countAuthorizedActiveStudents());
        out.put("branches", deduplicateIgnoreCase(studentRepository.findDistinctBranchesInBatch(batchId)));
        out.put("departments", deduplicateIgnoreCase(studentRepository.findDistinctDepartmentsInBatch(batchId)));
        out.put("graduationBatches", deduplicateIgnoreCase(studentRepository.findDistinctGraduationBatchesInBatch(batchId)));
        out.put("genders", deduplicateIgnoreCase(studentRepository.findDistinctGendersInBatch(batchId)));
        return out;
    }

    @Transactional(readOnly = true)
    public List<StudentDto.Response> filterStudents(
            String gender,
            Boolean pwd,
            BigDecimal minCgpa,
            BigDecimal maxCgpa,
            String branch,
            String department,
            Integer maxActiveBacklogs,
            String graduationBatch
    ) {
        return toDtosBulk(filterEligibleEntities(gender, pwd, minCgpa, maxCgpa, branch, department, maxActiveBacklogs, graduationBatch));
    }

    @Transactional(readOnly = true)
    public List<Student> filterEligibleEntities(
            String gender,
            Boolean pwd,
            BigDecimal minCgpa,
            BigDecimal maxCgpa,
            String branch,
            String department,
            Integer maxActiveBacklogs,
            String graduationBatch
    ) {
        if (minCgpa != null && maxCgpa != null && minCgpa.compareTo(maxCgpa) > 0) {
            throw new BadRequestException("Minimum CGPA cannot exceed Maximum CGPA.");
        }
        Long activeBatchId = masterSheetAuthService.getAuthoritativeActiveBatch()
                .map(MasterSheetBatch::getId)
                .orElse(null);
        if (activeBatchId == null) {
            return List.of();
        }
        String cleanGender = cleanFilterValue(gender);
        String cleanBranch = cleanFilterValue(branch);
        String cleanDept = cleanFilterValue(department);
        String cleanGradBatch = cleanFilterValue(graduationBatch);
        return studentRepository.filterEligibleStudentsInBatch(
                activeBatchId, cleanGender, pwd, minCgpa, maxCgpa, cleanBranch, cleanDept, maxActiveBacklogs, cleanGradBatch
        );
    }

    @Transactional(readOnly = true)
    public List<Student> filterEligibleEntitiesFromJson(String eligibilityFilterJson) {
        if (eligibilityFilterJson == null || eligibilityFilterJson.isBlank()) {
            return filterEligibleEntities(null, null, null, null, null, null, null, null);
        }
        try {
            Map<String, Object> f = objectMapper.readValue(eligibilityFilterJson, new TypeReference<>() {});
            String gender = asNullableString(f.get("gender"));
            Boolean pwd = parsePwdFilter(f.get("pwd"));
            BigDecimal minCgpa = parseBigDecimal(f.get("minCgpa"));
            BigDecimal maxCgpa = parseBigDecimal(f.get("maxCgpa"));
            String branch = asNullableString(f.get("branch"));
            String department = asNullableString(f.get("department"));
            Integer maxActiveBacklogs = parseInteger(f.get("maxActiveBacklogs"));
            String graduationBatch = asNullableString(f.get("graduationBatch"));
            return filterEligibleEntities(gender, pwd, minCgpa, maxCgpa, branch, department, maxActiveBacklogs, graduationBatch);
        } catch (BadRequestException ex) {
            throw ex;
        } catch (Exception ex) {
            return filterEligibleEntities(null, null, null, null, null, null, null, null);
        }
    }

    private String cleanFilterValue(String val) {
        if (val == null || val.isBlank() || "ALL".equalsIgnoreCase(val.trim())) {
            return null;
        }
        return val.trim();
    }

    private String asNullableString(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }

    private Boolean parsePwdFilter(Object o) {
        if (o == null) return null;
        if (o instanceof Boolean b) return b;
        String s = String.valueOf(o).trim().toUpperCase(java.util.Locale.ROOT);
        if (s.isEmpty() || "ALL".equals(s)) return null;
        if ("PWD".equals(s) || "TRUE".equals(s) || "YES".equals(s)) return Boolean.TRUE;
        if ("NON_PWD".equals(s) || "FALSE".equals(s) || "NO".equals(s)) return Boolean.FALSE;
        return null;
    }

    private BigDecimal parseBigDecimal(Object o) {
        String s = asNullableString(o);
        if (s == null) return null;
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Integer parseInteger(Object o) {
        String s = asNullableString(o);
        if (s == null) return null;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private List<String> deduplicateIgnoreCase(List<String> values) {
        java.util.Map<String, String> unique = new java.util.LinkedHashMap<>();
        for (String v : values) {
            if (v == null) continue;
            String trimmed = v.trim();
            if (trimmed.isEmpty()) continue;
            String key = trimmed.toLowerCase(java.util.Locale.ROOT);
            unique.putIfAbsent(key, trimmed);
        }
        return new ArrayList<>(unique.values());
    }

    /**
     * Converts a list of Student entities to DTOs using 3 bulk queries instead of 3*N queries.
     */
    private List<StudentDto.Response> toDtosBulk(List<Student> students) {
        if (students.isEmpty()) {
            return List.of();
        }
        Long activeBatchId = masterSheetAuthService.getAuthoritativeActiveBatch()
                .map(MasterSheetBatch::getId)
                .orElse(null);

        java.util.Set<String> validPairs = new java.util.HashSet<>();
        if (activeBatchId != null) {
            for (Object[] pair : masterSheetRecordRepository.findValidEmailAndCodePairsByBatchId(activeBatchId)) {
                String e = pair[0] != null ? String.valueOf(pair[0]).trim().toLowerCase(java.util.Locale.ROOT) : "";
                String c = pair[1] != null ? String.valueOf(pair[1]).trim().toUpperCase(java.util.Locale.ROOT) : "";
                if (!e.isEmpty() && !c.isEmpty()) {
                    validPairs.add(e + "\0" + c);
                }
            }
        }

        Map<Long, String> latestIdStatusMap = new HashMap<>();
        for (Object[] row : idVerificationRepository.findLatestStatusPerStudent()) {
            Long sid = (Long) row[0];
            Object status = row[1];
            if (sid != null && status != null) {
                latestIdStatusMap.put(sid, status.toString());
            }
        }

        List<StudentDto.Response> out = new ArrayList<>(students.size());
        for (Student s : students) {
            String key = (s.getEmail() != null ? s.getEmail().trim().toLowerCase(java.util.Locale.ROOT) : "")
                    + "\0"
                    + (s.getStudentCode() != null ? s.getStudentCode().trim().toUpperCase(java.util.Locale.ROOT) : "");
            boolean authorized = activeBatchId != null
                    && Boolean.TRUE.equals(s.getActive())
                    && activeBatchId.equals(s.getMasterSheetBatchId())
                    && validPairs.contains(key);
            String latestIdStatus = latestIdStatusMap.getOrDefault(s.getId(), "NOT_SUBMITTED");
            out.add(buildDto(s, authorized, latestIdStatus));
        }
        return out;
    }

    public StudentDto.Response toDto(Student s) {
        boolean authorized = masterSheetAuthService.isStudentEntityAuthorized(s);
        String latestStatus = idVerificationRepository.findTopByStudentIdOrderBySubmittedAtDesc(s.getId())
                .map(IdVerification::getStatus)
                .map(Enum::name)
                .orElse("NOT_SUBMITTED");
        return buildDto(s, authorized, latestStatus);
    }

    private StudentDto.Response buildDto(Student s, boolean masterSheetAuthorized, String latestIdStatus) {
        StudentDto.Response dto = new StudentDto.Response();
        dto.setId(s.getId());
        dto.setStudentCode(s.getStudentCode());
        dto.setSerialNumber(s.getSerialNumber());
        dto.setFullName(s.getFullName());
        dto.setEmail(s.getEmail());
        dto.setCollegeEmail(s.getCollegeEmail() != null && !s.getCollegeEmail().isBlank() ? s.getCollegeEmail() : s.getEmail());
        dto.setPersonalEmail(s.getPersonalEmail());
        dto.setPhone(s.getPhone());
        dto.setDepartment(s.getDepartment());
        dto.setBranch(s.getBranch());
        dto.setYearOfStudy(s.getYearOfStudy());
        dto.setCgpa(s.getCgpa());
        dto.setActiveBacklogs(s.getActiveBacklogs());
        dto.setBacklogsHistory(s.getBacklogsHistory());
        dto.setGraduationBatch(s.getGraduationBatch());
        dto.setTenthScore(s.getTenthScore());
        dto.setTwelfthScore(s.getTwelfthScore());
        dto.setGender(s.getGender());
        dto.setPwd(s.getPwd());
        dto.setExtraAttributes(parseExtraAttributes(s.getExtraAttributesJson()));
        dto.setMasterSheetBatchId(s.getMasterSheetBatchId());
        dto.setMasterSheetAuthorized(masterSheetAuthorized);
        dto.setActive(s.getActive());
        dto.setCreatedAt(s.getCreatedAt());
        dto.setLatestIdVerificationStatus(latestIdStatus);
        return dto;
    }

    private Map<String, String> parseExtraAttributes(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }
}
