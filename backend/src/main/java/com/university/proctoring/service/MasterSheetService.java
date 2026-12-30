package com.university.proctoring.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.dto.MasterSheetDto;
import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.entity.enums.MasterSheetValidationStatus;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ForbiddenException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.MasterSheetBatchRepository;
import com.university.proctoring.repository.MasterSheetRecordRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.AuthenticatedUser;
import com.university.proctoring.security.SecurityUtils;
import jakarta.annotation.PreDestroy;
import org.apache.poi.ss.usermodel.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

@Service
public class MasterSheetService {

    private static final Logger log = LoggerFactory.getLogger(MasterSheetService.class);
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern REG_NO_PATTERN = Pattern.compile("^[A-Za-z0-9/_\\-. ]{1,64}$");
    private static final Pattern NUMERIC_PATTERN = Pattern.compile("^-?\\d+(\\.\\d+)?$");
    private static final int DIFF_SAMPLE_LIMIT = 25;

    private final MasterSheetBatchRepository batchRepository;
    private final MasterSheetRecordRepository recordRepository;
    private final StudentRepository studentRepository;
    private final UserAccountRepository userAccountRepository;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final com.university.proctoring.security.JwtService jwtService;
    private final StudentService studentService;
    private final MasterSheetAuthorizationService masterSheetAuthService;
    private final ExecutorService jobExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "master-sheet-job");
        t.setDaemon(true);
        return t;
    });

    public MasterSheetService(
            MasterSheetBatchRepository batchRepository,
            MasterSheetRecordRepository recordRepository,
            StudentRepository studentRepository,
            UserAccountRepository userAccountRepository,
            PasswordEncoder passwordEncoder,
            ObjectMapper objectMapper,
            TransactionTemplate transactionTemplate,
            com.university.proctoring.security.JwtService jwtService,
            StudentService studentService,
            MasterSheetAuthorizationService masterSheetAuthService
    ) {
        this.batchRepository = batchRepository;
        this.recordRepository = recordRepository;
        this.studentRepository = studentRepository;
        this.userAccountRepository = userAccountRepository;
        this.passwordEncoder = passwordEncoder;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
        this.jwtService = jwtService;
        this.studentService = studentService;
        this.masterSheetAuthService = masterSheetAuthService;
    }

    @PreDestroy
    public void shutdownExecutor() {
        jobExecutor.shutdownNow();
    }

    @Transactional(readOnly = true)
    public List<MasterSheetDto.BatchSummaryResponse> listBatches() {
        return batchRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::toSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public MasterSheetDto.UploadReportResponse getBatchReport(Long batchId) {
        MasterSheetBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Master sheet batch not found: " + batchId));
        List<MasterSheetRecord> records = recordRepository.findByBatchIdOrderByRowNumberAsc(batchId);
        return toUploadReport(batch, records);
    }

    @Transactional(readOnly = true)
    public MasterSheetDto.JobStatusResponse getJobStatus(String jobId) {
        MasterSheetBatch batch = batchRepository.findByJobId(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Upload job not found: " + jobId));
        return toJobStatus(batch, false);
    }

    @Transactional(readOnly = true)
    public MasterSheetDto.JobStatusResponse checkUploadByHash(String fileSha256, String idempotencyKey) {
        if (notBlank(idempotencyKey)) {
            Optional<MasterSheetBatch> byKey = batchRepository.findByIdempotencyKey(idempotencyKey.trim());
            if (byKey.isPresent()) {
                return toJobStatus(byKey.get(), true);
            }
        }
        if (notBlank(fileSha256)) {
            List<MasterSheetBatch> byHash = batchRepository.findByFileSha256OrderByCreatedAtDesc(fileSha256.trim().toLowerCase(Locale.ROOT));
            if (!byHash.isEmpty()) {
                return toJobStatus(byHash.get(0), true);
            }
        }
        return null;
    }

    /**
     * Fast, idempotent async upload endpoint handler:
     * - Validates file metadata and computes SHA-256.
     * - Reuses an existing batch if the same idempotencyKey was already submitted.
     * - If activateImmediately=true and an ACTIVE batch already exists, verifies officerPassword upfront.
     * - Creates a PROCESSING job row and dispatches parsing/validation/activation off the HTTP thread.
     */
    private static final long MASTER_SHEET_UNLOCK_TTL_MS = 30L * 60L * 1000L; // 30 minutes

    public Map<String, Object> unlockMasterSheetSession(String officerPassword) {
        AuthenticatedUser actor = SecurityUtils.getCurrentUser()
                .orElseThrow(() -> new ForbiddenException("Officer authentication required."));
        if (!notBlank(officerPassword)) {
            throw new BadRequestException("Please enter your officer account password.");
        }
        UserAccount officer = userAccountRepository.findByEmailIgnoreCase(actor.email())
                .orElseThrow(() -> new ForbiddenException("Authenticated officer account not found."));
        if (!passwordEncoder.matches(officerPassword, officer.getPasswordHash())) {
            throw new ForbiddenException("Incorrect password. Master Sheet access denied.");
        }
        String token = jwtService.generateMasterSheetAccessToken(officer.getId(), officer.getEmail(), MASTER_SHEET_UNLOCK_TTL_MS);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("unlocked", true);
        resp.put("accessToken", token);
        resp.put("expiresInSeconds", MASTER_SHEET_UNLOCK_TTL_MS / 1000L);
        return resp;
    }

    public void assertUnlockedSession(String masterSheetToken) {
        AuthenticatedUser actor = SecurityUtils.getCurrentUser()
                .orElseThrow(() -> new ForbiddenException("Officer authentication required."));
        if (!jwtService.isValidMasterSheetAccessToken(masterSheetToken, actor.email())) {
            throw new ForbiddenException("Master Sheet session is locked or expired. Please enter your password again.");
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getActiveMasterSheetStatus() {
        MasterSheetBatch active = batchRepository.findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE).orElse(null);
        long authorizedCount = 0L;
        if (active != null) {
            List<Student> activeStudents = studentRepository.findAll().stream()
                    .filter(s -> Boolean.TRUE.equals(s.getActive()) && Objects.equals(s.getMasterSheetBatchId(), active.getId()))
                    .toList();
            Set<String> validPairs = new HashSet<>();
            for (Object[] pair : recordRepository.findValidEmailAndCodePairsByBatchId(active.getId())) {
                String e = pair[0] != null ? String.valueOf(pair[0]).trim().toLowerCase(Locale.ROOT) : "";
                String c = pair[1] != null ? String.valueOf(pair[1]).trim().toUpperCase(Locale.ROOT) : "";
                if (!e.isEmpty() && !c.isEmpty()) {
                    validPairs.add(e + "\0" + c);
                }
            }
            for (Student s : activeStudents) {
                String key = (s.getEmail() != null ? s.getEmail().trim().toLowerCase(Locale.ROOT) : "")
                        + "\0"
                        + (s.getStudentCode() != null ? s.getStudentCode().trim().toUpperCase(Locale.ROOT) : "");
                if (validPairs.contains(key)) {
                    authorizedCount++;
                }
            }
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("configured", active != null);
        resp.put("status", active != null ? "ACTIVE" : "NOT_CONFIGURED");
        resp.put("activeFilename", active != null ? active.getOriginalFilename() : null);
        resp.put("lastUpdatedAt", active != null ? active.getActivatedAt() : null);
        resp.put("totalRows", active != null ? active.getTotalRows() : 0);
        resp.put("validRows", active != null ? active.getValidRows() : 0);
        resp.put("invalidRows", active != null ? active.getInvalidRows() : 0);
        resp.put("duplicateRows", active != null ? active.getDuplicateRows() : 0);
        resp.put("authorizedStudents", authorizedCount);
        return resp;
    }

    /**
     * Transactional Reset Master Sheet:
     * - Verifies officer account password and explicit confirmation.
     * - Archives/deactivates all ACTIVE Master Sheet batches.
     * - Marks ALL students and STUDENT user_accounts as active=false (revokes logins & existing JWTs).
     * - Preserves ALL student identity rows and ALL historical exam attempts, answers, results,
     *   violations, ID verifications, screen-share sessions, and exam assignments.
     */
    public Map<String, Object> resetActiveMasterSheet(String officerPassword, boolean confirmed) {
        AuthenticatedUser actor = SecurityUtils.getCurrentUser()
                .orElseThrow(() -> new ForbiddenException("Officer authentication required."));
        if (!confirmed) {
            throw new BadRequestException("Final confirmation is required to reset the Master Sheet.");
        }
        if (!notBlank(officerPassword)) {
            throw new BadRequestException("Officer password confirmation is required to reset the Master Sheet.");
        }
        UserAccount officer = userAccountRepository.findByEmailIgnoreCase(actor.email())
                .orElseThrow(() -> new ForbiddenException("Authenticated officer account not found."));
        if (!passwordEncoder.matches(officerPassword, officer.getPasswordHash())) {
            throw new ForbiddenException("Incorrect officer password. Master Sheet was not reset.");
        }

        final int[] counts = new int[3]; // [deactivatedBatches, deactivatedStudents, deactivatedAccounts]
        transactionTemplate.executeWithoutResult(st -> {
            List<MasterSheetBatch> activeBatches = batchRepository.findByStatus(BatchStatus.ACTIVE);
            for (MasterSheetBatch b : activeBatches) {
                b.setStatus(BatchStatus.ARCHIVED);
                b.setProcessingStage("RESET");
                counts[0]++;
            }
            if (!activeBatches.isEmpty()) {
                batchRepository.saveAll(activeBatches);
            }

            List<Student> activeStudents = studentRepository.findAll().stream()
                    .filter(s -> Boolean.TRUE.equals(s.getActive()))
                    .toList();
            for (Student s : activeStudents) {
                s.setActive(false);
            }
            if (!activeStudents.isEmpty()) {
                studentRepository.saveAll(activeStudents);
                counts[1] = activeStudents.size();
            }

            List<UserAccount> activeStudentAccounts = userAccountRepository.findAll().stream()
                    .filter(u -> "STUDENT".equalsIgnoreCase(u.getRole()) && Boolean.TRUE.equals(u.getActive()))
                    .toList();
            for (UserAccount u : activeStudentAccounts) {
                u.setActive(false);
            }
            if (!activeStudentAccounts.isEmpty()) {
                userAccountRepository.saveAll(activeStudentAccounts);
                counts[2] = activeStudentAccounts.size();
            }
        });
        masterSheetAuthService.invalidateCache();

        Map<String, Object> result = getActiveMasterSheetStatus();
        result.put("deactivatedBatches", counts[0]);
        result.put("deactivatedStudents", counts[1]);
        result.put("deactivatedAccounts", counts[2]);
        result.put("message", "Master Sheet reset successfully. All student login access has been revoked while historical examination records remain preserved.");
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getActiveRosterSummary() {
        MasterSheetBatch active = batchRepository.findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE).orElse(null);
        List<com.university.proctoring.dto.StudentDto.Response> allDtos = studentService.search(null, null, null, null);
        List<com.university.proctoring.dto.StudentDto.Response> activeRoster = allDtos.stream()
                .filter(s -> Boolean.TRUE.equals(s.getMasterSheetAuthorized()))
                .sorted(Comparator.comparingInt(s -> parseSerialForSort(s.getSerialNumber())))
                .toList();

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("activeFilename", active != null ? active.getOriginalFilename() : null);
        resp.put("lastUpdatedAt", active != null ? active.getActivatedAt() : null);
        resp.put("totalRowsInSheet", active != null ? active.getTotalRows() : activeRoster.size());
        resp.put("invalidRowsInSheet", active != null ? active.getInvalidRows() : 0);
        resp.put("duplicateRowsInSheet", active != null ? active.getDuplicateRows() : 0);
        resp.put("totalStudents", activeRoster.size());
        resp.put("authorizedStudents", activeRoster.size());
        resp.put("students", activeRoster);
        return resp;
    }

    private int parseSerialForSort(String sno) {
        if (sno == null || sno.isBlank()) return Integer.MAX_VALUE;
        try {
            return Integer.parseInt(sno.trim());
        } catch (NumberFormatException ex) {
            return Integer.MAX_VALUE;
        }
    }

    /**
     * Straightforward Save Changes operation for the active Master Sheet roster.
     * Applies officer edits, new students, and removals atomically:
     * - Existing student accounts keep their existing password hashes.
     * - New students get accounts with initial password = email prefix before '@'.
     * - Removed students are deactivated (never deleted) so all historical exam data stays intact.
     */
    public Map<String, Object> saveActiveRoster(List<Map<String, Object>> studentRows, List<Long> removeStudentIds) {
        if (studentRows == null || studentRows.isEmpty()) {
            throw new BadRequestException("Cannot save an empty Master Sheet roster.");
        }
        Set<Long> removeSet = removeStudentIds != null ? new HashSet<>(removeStudentIds) : Set.of();

        // Filter out removed rows and validate mandatory identity + duplicates
        List<Map<String, Object>> keptRows = new ArrayList<>();
        Set<String> seenEmails = new HashSet<>();
        Set<String> seenRolls = new HashSet<>();
        List<String> errors = new ArrayList<>();
        int rowIdx = 0;
        for (Map<String, Object> row : studentRows) {
            Object idObj = row.get("id");
            Long existingId = idObj instanceof Number n ? n.longValue() : null;
            if (existingId != null && removeSet.contains(existingId)) {
                continue;
            }
            rowIdx++;
            String name = strVal(row.get("fullName"));
            String roll = strVal(row.get("studentCode"));
            String collegeEmailInput = strVal(row.get("collegeEmail"));
            String email = notBlank(collegeEmailInput) ? collegeEmailInput : strVal(row.get("email"));
            String personalEmail = strVal(row.get("personalEmail"));

            if (!notBlank(name)) errors.add("Row " + rowIdx + ": Name is required.");
            if (!notBlank(roll)) errors.add("Row " + rowIdx + ": Roll Number is required.");
            if (!notBlank(email) || !EMAIL_PATTERN.matcher(email.trim()).matches()) {
                errors.add("Row " + rowIdx + ": Valid College Email is required (Personal Email cannot be substituted).");
            }
            if (notBlank(personalEmail) && notBlank(email)
                    && personalEmail.trim().equalsIgnoreCase(email.trim())
                    && !notBlank(collegeEmailInput)) {
                errors.add("Row " + rowIdx + ": College Email must not be substituted with Personal Email.");
            }
            String normEmail = email != null ? email.trim().toLowerCase(Locale.ROOT) : "";
            String normRoll = roll != null ? roll.trim().toUpperCase(Locale.ROOT) : "";
            if (!normEmail.isEmpty() && !seenEmails.add(normEmail)) {
                errors.add("Row " + rowIdx + ": Duplicate College Email (" + normEmail + ").");
            }
            if (!normRoll.isEmpty() && !seenRolls.add(normRoll)) {
                errors.add("Row " + rowIdx + ": Duplicate Roll Number (" + normRoll + ").");
            }
            keptRows.add(row);
        }
        if (!errors.isEmpty()) {
            throw new BadRequestException("Validation failed: " + String.join(" ", errors.subList(0, Math.min(5, errors.size()))));
        }
        if (keptRows.isEmpty()) {
            throw new BadRequestException("Cannot remove all students from the active Master Sheet.");
        }

        // Pre-hash passwords for genuinely new emails outside the transaction
        Set<String> existingAccountEmails = new HashSet<>();
        for (UserAccount ua : userAccountRepository.findAll()) {
            if (ua.getEmail() != null) existingAccountEmails.add(ua.getEmail().trim().toLowerCase(Locale.ROOT));
        }
        List<String> newEmails = keptRows.stream()
                .map(r -> strVal(r.get("email")).trim().toLowerCase(Locale.ROOT))
                .filter(e -> !existingAccountEmails.contains(e))
                .distinct()
                .toList();
        Map<String, String> hashes = new java.util.concurrent.ConcurrentHashMap<>();
        newEmails.parallelStream().forEach(e -> hashes.put(e, passwordEncoder.encode(deriveInitialPasswordFromEmail(e))));

        AuthenticatedUser actor = SecurityUtils.getCurrentUser().orElse(null);
        transactionTemplate.executeWithoutResult(status -> {
            MasterSheetBatch currentActive = batchRepository
                    .findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE)
                    .orElse(null);
            String filename = currentActive != null ? currentActive.getOriginalFilename() : "Master Sheet (Manual)";
            String colMapJson = currentActive != null ? currentActive.getColumnMappingJson() : null;

            for (MasterSheetBatch prev : batchRepository.findByStatus(BatchStatus.ACTIVE)) {
                prev.setStatus(BatchStatus.ARCHIVED);
                batchRepository.save(prev);
            }

            MasterSheetBatch next = new MasterSheetBatch();
            next.setJobId("ms-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
            next.setBatchName("Master Sheet");
            next.setOriginalFilename(filename);
            next.setColumnMappingJson(colMapJson);
            next.setStatus(BatchStatus.ACTIVE);
            next.setProcessingStage("COMPLETED");
            next.setProgressPercent(100);
            next.setTotalRows(keptRows.size());
            next.setProcessedRows(keptRows.size());
            next.setValidRows(keptRows.size());
            next.setSavedRows(keptRows.size());
            next.setDuplicateRows(0);
            next.setInvalidRows(0);
            next.setFailedRows(0);
            next.setActivatedAt(LocalDateTime.now());
            if (actor != null) {
                next.setUploadedByAdminId(actor.adminId());
                next.setUploadedByEmail(actor.email());
            }
            next = batchRepository.save(next);

            List<Student> allStudents = studentRepository.findAll();
            Map<Long, Student> byId = new HashMap<>();
            Map<String, Student> byCode = new HashMap<>();
            Map<String, Student> byEmail = new HashMap<>();
            for (Student s : allStudents) {
                byId.put(s.getId(), s);
                if (s.getStudentCode() != null) byCode.put(s.getStudentCode().trim().toUpperCase(Locale.ROOT), s);
                if (s.getEmail() != null) byEmail.put(s.getEmail().trim().toLowerCase(Locale.ROOT), s);
            }
            List<UserAccount> allAccounts = userAccountRepository.findAll();
            Map<Long, UserAccount> accBySid = new HashMap<>();
            Map<String, UserAccount> accByEmail = new HashMap<>();
            for (UserAccount ua : allAccounts) {
                if (ua.getStudentId() != null) accBySid.put(ua.getStudentId(), ua);
                if (ua.getEmail() != null) accByEmail.put(ua.getEmail().trim().toLowerCase(Locale.ROOT), ua);
            }

            List<Student> studentsToSave = new ArrayList<>();
            List<MasterSheetRecord> recordsToSave = new ArrayList<>();
            List<UserAccount> accountsToSave = new ArrayList<>();

            int seq = 0;
            for (Map<String, Object> row : keptRows) {
                seq++;
                Long rowId = row.get("id") instanceof Number n ? n.longValue() : null;
                String collegeEmailRaw = strVal(row.get("collegeEmail"));
                String normEmail = (notBlank(collegeEmailRaw) ? collegeEmailRaw : strVal(row.get("email"))).trim().toLowerCase(Locale.ROOT);
                String personalRaw = strVal(row.get("personalEmail"));
                String normPersonal = notBlank(personalRaw) ? personalRaw.trim().toLowerCase(Locale.ROOT) : null;
                String cleanCode = strVal(row.get("studentCode")).trim();
                String codeKey = cleanCode.toUpperCase(Locale.ROOT);

                Student student = rowId != null ? byId.get(rowId) : null;
                if (student == null) student = byCode.get(codeKey);
                if (student == null) student = byEmail.get(normEmail);
                if (student == null) student = new Student();

                String sno = resolveSerialNumber(strVal(row.get("serialNumber")), seq);
                student.setSerialNumber(truncate(sno, 32));
                student.setStudentCode(truncate(cleanCode, 64));
                student.setFullName(truncate(strVal(row.get("fullName")), 120));
                student.setEmail(truncate(normEmail, 160));
                student.setCollegeEmail(truncate(normEmail, 160));
                if (normPersonal != null || row.containsKey("personalEmail")) {
                    student.setPersonalEmail(truncate(normPersonal, 160));
                }
                student.setPhone(truncate(strVal(row.get("phone")), 24));
                student.setBranch(truncate(strVal(row.get("branch")), 100));
                String dept = strVal(row.get("department"));
                student.setDepartment(truncate(notBlank(dept) ? dept : strVal(row.get("branch")), 100));
                student.setGraduationBatch(truncate(strVal(row.get("graduationBatch")), 64));
                student.setTenthScore(truncate(strVal(row.get("tenthScore")), 32));
                student.setTwelfthScore(truncate(strVal(row.get("twelfthScore")), 32));
                student.setBacklogsHistory(truncate(strVal(row.get("backlogsHistory")), 255));
                student.setGender(truncate(strVal(row.get("gender")), 24));
                if (row.get("pwd") instanceof Boolean b) student.setPwd(b);
                if (row.get("cgpa") != null && notBlank(String.valueOf(row.get("cgpa")))) {
                    try {
                        student.setCgpa(new BigDecimal(String.valueOf(row.get("cgpa")).trim()).setScale(2, RoundingMode.HALF_UP));
                    } catch (Exception ignored) {
                    }
                } else {
                    student.setCgpa(null);
                }
                if (row.get("activeBacklogs") != null && notBlank(String.valueOf(row.get("activeBacklogs")))) {
                    try {
                        student.setActiveBacklogs(Integer.parseInt(String.valueOf(row.get("activeBacklogs")).trim()));
                    } catch (Exception ignored) {
                    }
                } else {
                    student.setActiveBacklogs(null);
                }
                if (row.get("extraAttributes") instanceof Map<?, ?> em) {
                    student.setExtraAttributesJson(em.isEmpty() ? null : serializeObjectQuietly(em));
                }
                student.setMasterSheetBatchId(next.getId());
                student.setActive(true);
                studentsToSave.add(student);
            }

            studentRepository.saveAll(studentsToSave);
            studentRepository.flush();

            Set<Long> activeIds = new HashSet<>();
            int recNum = 0;
            for (Student s : studentsToSave) {
                recNum++;
                activeIds.add(s.getId());
                MasterSheetRecord rec = new MasterSheetRecord();
                rec.setBatch(next);
                rec.setRowNumber(recNum + 1);
                rec.setSerialNumber(s.getSerialNumber());
                rec.setFullName(s.getFullName());
                rec.setStudentCode(s.getStudentCode());
                rec.setEmail(s.getEmail());
                rec.setCollegeEmail(s.getCollegeEmail() != null ? s.getCollegeEmail() : s.getEmail());
                rec.setPersonalEmail(s.getPersonalEmail());
                rec.setPhone(s.getPhone());
                rec.setDepartment(s.getDepartment());
                rec.setBranch(s.getBranch());
                rec.setYearOfStudy(s.getYearOfStudy());
                rec.setCgpa(s.getCgpa());
                rec.setActiveBacklogs(s.getActiveBacklogs());
                rec.setBacklogsHistory(s.getBacklogsHistory());
                rec.setGraduationBatch(s.getGraduationBatch());
                rec.setTenthScore(s.getTenthScore());
                rec.setTwelfthScore(s.getTwelfthScore());
                rec.setGender(s.getGender());
                rec.setPwd(Boolean.TRUE.equals(s.getPwd()));
                rec.setExtraAttributesJson(s.getExtraAttributesJson());
                rec.setValidationStatus(MasterSheetValidationStatus.VALID);
                rec.setValidationMessage("Validated");
                rec.setLinkedStudentId(s.getId());
                recordsToSave.add(rec);

                String normEmail = s.getEmail().trim().toLowerCase(Locale.ROOT);
                UserAccount ua = accBySid.get(s.getId());
                if (ua == null) ua = accByEmail.get(normEmail);
                if (ua != null) {
                    if ("STUDENT".equals(ua.getRole())) {
                        ua.setFullName(s.getFullName());
                        ua.setDepartment(s.getDepartment());
                        ua.setStudentId(s.getId());
                        if (!normEmail.equalsIgnoreCase(ua.getEmail()) && !accByEmail.containsKey(normEmail)) {
                            ua.setEmail(normEmail);
                        }
                        ua.setEmailVerified(true);
                        ua.setActive(true);
                        ua.setPasswordSetupRequired(false);
                        accountsToSave.add(ua);
                    }
                } else {
                    UserAccount created = new UserAccount();
                    created.setEmail(normEmail);
                    created.setPasswordHash(hashes.computeIfAbsent(normEmail, e -> passwordEncoder.encode(deriveInitialPasswordFromEmail(e))));
                    created.setRole("STUDENT");
                    created.setFullName(s.getFullName());
                    created.setDepartment(s.getDepartment());
                    created.setStudentId(s.getId());
                    created.setEmailVerified(true);
                    created.setActive(true);
                    created.setPasswordSetupRequired(false);
                    created.setMustChangePassword(true);
                    accountsToSave.add(created);
                }
            }

            // Deactivate removed students & accounts (NEVER delete historical records)
            List<Student> toDeactivate = new ArrayList<>();
            for (Student s : allStudents) {
                if (s.getId() != null && !activeIds.contains(s.getId())) {
                    if (Boolean.TRUE.equals(s.getActive())) {
                        s.setActive(false);
                        toDeactivate.add(s);
                    }
                    UserAccount ua = accBySid.get(s.getId());
                    if (ua == null && s.getEmail() != null) {
                        ua = accByEmail.get(s.getEmail().trim().toLowerCase(Locale.ROOT));
                    }
                    if (ua != null && "STUDENT".equals(ua.getRole()) && Boolean.TRUE.equals(ua.getActive())) {
                        ua.setActive(false);
                        accountsToSave.add(ua);
                    }
                }
            }

            if (!toDeactivate.isEmpty()) studentRepository.saveAll(toDeactivate);
            if (!accountsToSave.isEmpty()) userAccountRepository.saveAll(accountsToSave);
            if (!recordsToSave.isEmpty()) recordRepository.saveAll(recordsToSave);
        });
        masterSheetAuthService.invalidateCache();

        return getActiveRosterSummary();
    }

    private static String strVal(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    public MasterSheetDto.JobStatusResponse startUploadJob(
            MultipartFile file,
            String batchName,
            boolean activateImmediately,
            String idempotencyKey,
            String officerPassword
    ) {
        return startUploadJob(file, batchName, activateImmediately, idempotencyKey, officerPassword, false);
    }

    public MasterSheetDto.JobStatusResponse startUploadJob(
            MultipartFile file,
            String batchName,
            boolean activateImmediately,
            String idempotencyKey,
            String officerPassword,
            boolean passwordAlreadyVerified
    ) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Uploaded Excel file is empty.");
        }
        String originalFilename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "master-sheet.xlsx";
        String lower = originalFilename.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".xlsx") && !lower.endsWith(".xls")) {
            throw new BadRequestException("Unsupported file format. Please upload an Excel workbook (.xlsx or .xls).");
        }

        AuthenticatedUser actor = SecurityUtils.getCurrentUser().orElse(null);
        if (activateImmediately && !passwordAlreadyVerified) {
            verifyOfficerPasswordIfReplacingActive(actor, officerPassword);
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception ex) {
            throw new BadRequestException("Unable to read uploaded file: " + ex.getMessage());
        }

        String sha256 = computeSha256(bytes);
        String cleanKey = notBlank(idempotencyKey) ? truncate(idempotencyKey.trim(), 128) : null;

        if (cleanKey != null) {
            Optional<MasterSheetBatch> existing = batchRepository.findByIdempotencyKey(cleanKey);
            if (existing.isPresent()) {
                log.info("Idempotent Master Sheet upload reused batchId={} jobId={}",
                        existing.get().getId(), existing.get().getJobId());
                return toJobStatus(existing.get(), true);
            }
        }

        // Prevent accidental duplicate in-progress processing for identical bytes
        List<MasterSheetBatch> sameHash = batchRepository.findByFileSha256OrderByCreatedAtDesc(sha256);
        for (MasterSheetBatch prev : sameHash) {
            if (prev.getStatus() == BatchStatus.PROCESSING) {
                log.info("Reusing in-progress Master Sheet job batchId={} jobId={}", prev.getId(), prev.getJobId());
                return toJobStatus(prev, true);
            }
        }

        String jobId = "ms-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        MasterSheetBatch batch = new MasterSheetBatch();
        batch.setJobId(jobId);
        batch.setIdempotencyKey(cleanKey);
        batch.setFileSha256(sha256);
        batch.setBatchName(notBlank(batchName) ? batchName.trim() : "Master Sheet " + LocalDateTime.now().withNano(0));
        batch.setOriginalFilename(originalFilename);
        batch.setStatus(BatchStatus.PROCESSING);
        batch.setProcessingStage("QUEUED");
        batch.setProcessedRows(0);
        batch.setProgressPercent(5);
        if (actor != null) {
            batch.setUploadedByAdminId(actor.adminId());
            batch.setUploadedByEmail(actor.email());
        }
        batch = batchRepository.save(batch);
        final Long batchId = batch.getId();

        // Persist upload bytes to a temp file so the background thread never relies on request scope
        final Path tempFile;
        try {
            tempFile = Files.createTempFile("uniproctor-ms-" + jobId + "-", lower.endsWith(".xls") ? ".xls" : ".xlsx");
            Files.write(tempFile, bytes);
        } catch (Exception ex) {
            markBatchFailed(batchId, "Failed to stage upload file: " + ex.getMessage());
            throw new BadRequestException("Failed to stage uploaded file on server.");
        }

        jobExecutor.submit(() -> {
            try {
                byte[] fileBytes = Files.readAllBytes(tempFile);
                processBatchAsync(batchId, fileBytes, activateImmediately);
            } catch (Exception ex) {
                log.error("Master sheet job {} failed for batch {}: {}", jobId, batchId, ex.getMessage(), ex);
                markBatchFailed(batchId, safeError(ex));
            } finally {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (Exception ignored) {
                }
            }
        });

        return toJobStatus(batch, false);
    }

    /**
     * Synchronous upload method kept for direct callers/backward compatibility,
     * powered by the same optimized bulk parser and bulk activator.
     */
    public MasterSheetDto.UploadReportResponse uploadMasterSheet(
            MultipartFile file,
            String batchName,
            boolean activateImmediately
    ) {
        return uploadMasterSheet(file, batchName, activateImmediately, null);
    }

    public MasterSheetDto.UploadReportResponse uploadMasterSheet(
            MultipartFile file,
            String batchName,
            boolean activateImmediately,
            String officerPassword
    ) {
        MasterSheetDto.JobStatusResponse job = startUploadJob(file, batchName, activateImmediately, null, officerPassword);
        // Wait briefly for completion (background executor completes 400 rows in a few seconds)
        long deadline = System.currentTimeMillis() + 180_000L;
        while (System.currentTimeMillis() < deadline) {
            MasterSheetBatch current = batchRepository.findById(job.batchId())
                    .orElseThrow(() -> new ResourceNotFoundException("Batch disappeared: " + job.batchId()));
            if (current.getStatus() == BatchStatus.FAILED) {
                throw new BadRequestException(current.getErrorMessage() != null ? current.getErrorMessage() : "Master sheet processing failed.");
            }
            if (current.getStatus() != BatchStatus.PROCESSING) {
                return getBatchReport(job.batchId());
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new BadRequestException("Upload interrupted while processing.");
            }
        }
        throw new BadRequestException("Master sheet is still processing in background. Poll job " + job.jobId());
    }

    private void processBatchAsync(Long batchId, byte[] bytes, boolean activateImmediately) {
        updateStage(batchId, "PARSING", 0, 10);

        ParsedWorkbook parsed = parseAndValidateWorkbook(bytes, batchId);

        updateStage(batchId, "SAVING_RECORDS", parsed.totalRows, 55);
        transactionTemplate.executeWithoutResult(status -> {
            MasterSheetBatch batch = batchRepository.findById(batchId)
                    .orElseThrow(() -> new ResourceNotFoundException("Batch not found: " + batchId));
            for (MasterSheetRecord r : parsed.records) {
                r.setBatch(batch);
            }
            recordRepository.saveAll(parsed.records);
            recordRepository.flush();

            batch.setColumnMappingJson(parsed.columnMappingJson);
            batch.setTotalRows(parsed.totalRows);
            batch.setValidRows(parsed.validRows);
            batch.setDuplicateRows(parsed.duplicateRows);
            batch.setInvalidRows(parsed.invalidRows);
            batch.setFailedRows(parsed.duplicateRows + parsed.invalidRows);
            batch.setSavedRows(0);
            batch.setProcessedRows(parsed.totalRows);
            batch.setProgressPercent(activateImmediately ? 70 : 100);
            batch.setValidationReportJson(buildCompactSummaryJson(parsed.totalRows, parsed.validRows, parsed.duplicateRows, parsed.invalidRows));
            if (!activateImmediately) {
                batch.setStatus(BatchStatus.STAGED);
                batch.setProcessingStage("COMPLETED");
            }
            batchRepository.save(batch);
        });

        if (activateImmediately) {
            activateBatchInternalOptimized(batchId);
        }
    }

    private record ParsedWorkbook(
        String columnMappingJson,
        List<MasterSheetRecord> records,
        int totalRows,
        int validRows,
        int duplicateRows,
        int invalidRows
    ) {}

    private ParsedWorkbook parseAndValidateWorkbook(byte[] bytes, Long batchId) {
        Workbook workbook;
        try (InputStream is = new ByteArrayInputStream(bytes)) {
            workbook = WorkbookFactory.create(is);
        } catch (Exception ex) {
            throw new BadRequestException("Malformed or unreadable Excel workbook: " + ex.getMessage());
        }

        try (workbook) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new BadRequestException("The uploaded Excel workbook contains no sheets.");
            }
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();

            int headerRowIdx = MasterSheetColumnMapper.findHeaderRowIndex(sheet, formatter);
            if (headerRowIdx < 0) {
                throw new BadRequestException("No header row found in the uploaded Excel sheet.");
            }
            Row headerRow = sheet.getRow(headerRowIdx);
            MasterSheetColumnMapper.ColumnMapping mapping =
                    MasterSheetColumnMapper.mapHeaderRow(headerRow, headerRowIdx, formatter);

            updateStage(batchId, "VALIDATING", 0, 20);

            List<MasterSheetRecord> records = new ArrayList<>();
            Set<String> seenEmails = new HashSet<>();
            Set<String> seenCodes = new HashSet<>();

            int totalRows = 0;
            int validRows = 0;
            int duplicateRows = 0;
            int invalidRows = 0;

            int lastRow = sheet.getLastRowNum();
            int estRows = Math.max(1, lastRow - headerRowIdx);
            for (int r = headerRowIdx + 1; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (MasterSheetColumnMapper.isRowEmpty(row, formatter, evaluator)) {
                    continue;
                }
                totalRows++;
                int displayRowNum = r + 1;

                String fullName = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_NAME, formatter, evaluator);
                String regNo = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_STUDENT_CODE, formatter, evaluator);
                boolean hasDedicatedCollegeCol = mapping.getIndex(MasterSheetColumnMapper.FIELD_COLLEGE_EMAIL) != null;
                String collegeEmailRaw = hasDedicatedCollegeCol
                        ? MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_COLLEGE_EMAIL, formatter, evaluator)
                        : MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_EMAIL, formatter, evaluator);
                String personalEmailRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_PERSONAL_EMAIL, formatter, evaluator);
                // NEVER substitute Personal Email when College Email is missing or invalid!
                String email = collegeEmailRaw;

                String rawSerialNo = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_SERIAL_NUMBER, formatter, evaluator);
                // Always store a clean numeric serial number — never a raw formula like _xlfn.SEQUENCE(400)
                String serialNo = resolveSerialNumber(rawSerialNo, totalRows);

                String cgpaRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_CGPA, formatter, evaluator);
                String branchRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_BRANCH, formatter, evaluator);
                String deptRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_DEPARTMENT, formatter, evaluator);
                String activeBacklogsRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_ACTIVE_BACKLOGS, formatter, evaluator);
                String backlogsHistoryRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_BACKLOGS_HISTORY, formatter, evaluator);
                String graduationBatchRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_GRADUATION_BATCH, formatter, evaluator);
                String tenthScoreRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_TENTH_SCORE, formatter, evaluator);
                String twelfthScoreRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_TWELFTH_SCORE, formatter, evaluator);
                String genderRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_GENDER, formatter, evaluator);
                String pwdRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_PWD, formatter, evaluator);
                String phoneRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_PHONE, formatter, evaluator);
                String yearRaw = MasterSheetColumnMapper.readCell(row, mapping, MasterSheetColumnMapper.FIELD_YEAR_OF_STUDY, formatter, evaluator);

                String branch = trimOrNull(branchRaw);
                String department = notBlank(deptRaw) ? deptRaw.trim() : branch;

                Map<String, String> extras = extractExtraAttributesMap(headerRow, row, mapping, formatter, evaluator);
                List<String> errors = new ArrayList<>();
                List<String> warnings = new ArrayList<>();
                boolean isDuplicate = false;

                // Strictly validate ONLY the 3 mandatory identity fields
                if (!notBlank(fullName)) {
                    errors.add("Missing student name");
                }
                if (!notBlank(regNo)) {
                    errors.add("Missing Roll Number");
                } else if (!REG_NO_PATTERN.matcher(regNo.trim()).matches()) {
                    errors.add("Invalid Roll Number format: " + regNo);
                }
                if (!notBlank(email)) {
                    errors.add(notBlank(personalEmailRaw)
                            ? "Missing College Email (Personal Email cannot be substituted)"
                            : "Missing College Email address");
                } else if (!EMAIL_PATTERN.matcher(email.trim()).matches()) {
                    errors.add("Invalid College Email address: " + email
                            + (notBlank(personalEmailRaw) ? " (Personal Email cannot be substituted)" : ""));
                }

                // Optional academic fields are parsed gracefully & preserved verbatim (never wrongly reject valid students)
                BigDecimal parsedCgpa = parseFlexibleCgpa(cgpaRaw, extras, warnings);
                Integer parsedActiveBacklogs = parseFlexibleActiveBacklogs(activeBacklogsRaw, extras, warnings);
                String parsedTenth = trimOrNull(tenthScoreRaw);
                String parsedTwelfth = trimOrNull(twelfthScoreRaw);
                String normalizedGender = normalizeFlexibleGender(genderRaw);
                Boolean parsedPwd = parseFlexiblePwd(pwdRaw, extras);
                Integer parsedYear = parseFlexibleYear(yearRaw, warnings);

                String normEmail = email != null ? email.trim().toLowerCase(Locale.ROOT) : "";
                String normPersonalEmail = personalEmailRaw != null ? personalEmailRaw.trim().toLowerCase(Locale.ROOT) : null;
                String normCode = regNo != null ? regNo.trim().toUpperCase(Locale.ROOT) : "";
                if (!normEmail.isEmpty() && !seenEmails.add(normEmail)) {
                    isDuplicate = true;
                    errors.add("Duplicate College Email in workbook: " + normEmail);
                }
                if (!normCode.isEmpty() && !seenCodes.add(normCode)) {
                    isDuplicate = true;
                    errors.add("Duplicate Roll Number in workbook: " + normCode);
                }

                MasterSheetRecord record = new MasterSheetRecord();
                record.setRowNumber(displayRowNum);
                record.setSerialNumber(truncate(serialNo, 32));
                record.setFullName(truncate(fullName, 120));
                record.setStudentCode(truncate(regNo, 64));
                record.setEmail(notBlank(normEmail) ? truncate(normEmail, 160) : null);
                record.setCollegeEmail(notBlank(normEmail) ? truncate(normEmail, 160) : null);
                record.setPersonalEmail(notBlank(normPersonalEmail) ? truncate(normPersonalEmail, 160) : null);
                record.setPhone(truncate(phoneRaw, 32));
                record.setDepartment(truncate(department, 100));
                record.setBranch(truncate(branch, 100));
                record.setYearOfStudy(parsedYear);
                record.setCgpa(parsedCgpa);
                record.setActiveBacklogs(parsedActiveBacklogs);
                record.setBacklogsHistory(truncate(backlogsHistoryRaw, 255));
                record.setGraduationBatch(truncate(graduationBatchRaw, 64));
                record.setTenthScore(truncate(parsedTenth, 32));
                record.setTwelfthScore(truncate(parsedTwelfth, 32));
                record.setGender(normalizedGender);
                record.setPwd(Boolean.TRUE.equals(parsedPwd));
                record.setExtraAttributesJson(extras.isEmpty() ? null : serializeObjectQuietly(extras));

                if (isDuplicate) {
                    record.setValidationStatus(MasterSheetValidationStatus.DUPLICATE);
                    record.setValidationMessage(truncate(String.join("; ", errors), 1000));
                    duplicateRows++;
                } else if (!errors.isEmpty()) {
                    record.setValidationStatus(MasterSheetValidationStatus.INVALID);
                    record.setValidationMessage(truncate(String.join("; ", errors), 1000));
                    invalidRows++;
                } else {
                    record.setValidationStatus(MasterSheetValidationStatus.VALID);
                    record.setValidationMessage(
                        warnings.isEmpty() ? "Validated" : truncate("Validated (notes: " + String.join("; ", warnings) + ")", 1000)
                    );
                    validRows++;
                }

                records.add(record);
                if (totalRows % 100 == 0) {
                    int pct = 20 + Math.min(30, (int) ((totalRows * 30L) / estRows));
                    updateStage(batchId, "VALIDATING", totalRows, pct);
                }
            }

            if (totalRows == 0) {
                throw new BadRequestException("The uploaded Excel sheet contains no student data rows.");
            }

            return new ParsedWorkbook(
                    serializeObjectQuietly(mapping.toMetadataMap()),
                    records,
                    totalRows,
                    validRows,
                    duplicateRows,
                    invalidRows
            );
        } catch (BadRequestException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BadRequestException("Failed to process master sheet workbook: " + ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public MasterSheetDto.ReplacementPreviewResponse previewReplacement(Long batchId) {
        MasterSheetBatch replacement = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Master sheet batch not found: " + batchId));
        if (replacement.getStatus() == BatchStatus.PROCESSING) {
            throw new BadRequestException("This batch is still processing. Wait for validation to complete before previewing replacement.");
        }
        if (replacement.getStatus() == BatchStatus.FAILED) {
            throw new BadRequestException("Cannot activate a failed batch.");
        }

        List<MasterSheetRecord> replacementValid = recordRepository
                .findByBatchIdAndValidationStatusOrderByRowNumberAsc(batchId, MasterSheetValidationStatus.VALID);
        if (replacementValid.isEmpty()) {
            throw new BadRequestException("Cannot activate a master sheet batch with zero valid student records.");
        }

        MasterSheetBatch currentActive = batchRepository
                .findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE)
                .orElse(null);

        Map<String, MasterSheetRecord> currentByCode = new LinkedHashMap<>();
        if (currentActive != null && !currentActive.getId().equals(replacement.getId())) {
            List<MasterSheetRecord> curValid = recordRepository
                    .findByBatchIdAndValidationStatusOrderByRowNumberAsc(currentActive.getId(), MasterSheetValidationStatus.VALID);
            for (MasterSheetRecord r : curValid) {
                if (r.getStudentCode() != null) {
                    currentByCode.put(r.getStudentCode().trim().toUpperCase(Locale.ROOT), r);
                }
            }
        }

        List<MasterSheetDto.StudentDiffSample> added = new ArrayList<>();
        List<MasterSheetDto.StudentDiffSample> retained = new ArrayList<>();
        Set<String> newCodes = new HashSet<>();
        int addedCount = 0;
        int retainedCount = 0;

        for (MasterSheetRecord r : replacementValid) {
            String codeKey = r.getStudentCode().trim().toUpperCase(Locale.ROOT);
            newCodes.add(codeKey);
            if (currentByCode.containsKey(codeKey)) {
                retainedCount++;
                if (retained.size() < DIFF_SAMPLE_LIMIT) {
                    retained.add(new MasterSheetDto.StudentDiffSample(r.getStudentCode(), r.getFullName(), r.getEmail()));
                }
            } else {
                addedCount++;
                if (added.size() < DIFF_SAMPLE_LIMIT) {
                    added.add(new MasterSheetDto.StudentDiffSample(r.getStudentCode(), r.getFullName(), r.getEmail()));
                }
            }
        }

        List<MasterSheetDto.StudentDiffSample> removed = new ArrayList<>();
        int removedCount = 0;
        for (Map.Entry<String, MasterSheetRecord> entry : currentByCode.entrySet()) {
            if (!newCodes.contains(entry.getKey())) {
                removedCount++;
                MasterSheetRecord r = entry.getValue();
                if (removed.size() < DIFF_SAMPLE_LIMIT) {
                    removed.add(new MasterSheetDto.StudentDiffSample(r.getStudentCode(), r.getFullName(), r.getEmail()));
                }
            }
        }

        boolean requiresPassword = currentActive != null && !currentActive.getId().equals(replacement.getId());
        return new MasterSheetDto.ReplacementPreviewResponse(
                currentActive != null ? toSummary(currentActive) : null,
                toSummary(replacement),
                addedCount,
                retainedCount,
                removedCount,
                added,
                retained,
                removed,
                requiresPassword,
                "Historical exam attempts, submitted answers, results, violations, and proctoring evidence are permanently preserved. Removed students only lose login and API access."
        );
    }

    public MasterSheetDto.JobStatusResponse startActivateBatchJob(Long batchId, String officerPassword) {
        AuthenticatedUser actor = SecurityUtils.getCurrentUser().orElse(null);
        MasterSheetBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Master sheet batch not found: " + batchId));
        if (batch.getStatus() == BatchStatus.PROCESSING) {
            return toJobStatus(batch, true);
        }
        if (batch.getStatus() == BatchStatus.FAILED) {
            throw new BadRequestException("Cannot activate a failed batch.");
        }
        if (batch.getValidRows() == null || batch.getValidRows() == 0) {
            throw new BadRequestException("Cannot activate master sheet batch with zero valid student records.");
        }

        boolean isReplacingOtherActive = batchRepository.findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE)
                .map(active -> !active.getId().equals(batchId))
                .orElse(false);
        if (isReplacingOtherActive) {
            verifyOfficerPasswordIfReplacingActive(actor, officerPassword);
        }

        String jobId = notBlank(batch.getJobId()) ? batch.getJobId() : "ms-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        // Keep the previous ACTIVE batch intact while provisioning! Only set processing stage on the target batch.
        batch.setJobId(jobId);
        batch.setProcessingStage("PROVISIONING_ACCOUNTS");
        batch.setProgressPercent(70);
        batch.setErrorMessage(null);
        if (batch.getStatus() != BatchStatus.ACTIVE) {
            batch.setStatus(BatchStatus.PROCESSING);
        }
        batch = batchRepository.save(batch);

        final BatchStatus priorStatus = batch.getStatus() == BatchStatus.PROCESSING ? BatchStatus.STAGED : batch.getStatus();
        jobExecutor.submit(() -> {
            try {
                activateBatchInternalOptimized(batchId);
            } catch (Exception ex) {
                log.error("Async batch activation failed for batch {}: {}", batchId, ex.getMessage(), ex);
                transactionTemplate.executeWithoutResult(st -> {
                    batchRepository.findById(batchId).ifPresent(b -> {
                        if (b.getStatus() != BatchStatus.ACTIVE) {
                            b.setStatus(priorStatus);
                        }
                        b.setProcessingStage("FAILED");
                        b.setErrorMessage(safeError(ex));
                        batchRepository.save(b);
                    });
                });
            }
        });

        return toJobStatus(batch, false);
    }

    public MasterSheetDto.UploadReportResponse activateBatch(Long batchId) {
        return activateBatch(batchId, null);
    }

    public MasterSheetDto.UploadReportResponse activateBatch(Long batchId, String officerPassword) {
        AuthenticatedUser actor = SecurityUtils.getCurrentUser().orElse(null);
        boolean isReplacingOtherActive = batchRepository.findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE)
                .map(active -> !active.getId().equals(batchId))
                .orElse(false);
        if (isReplacingOtherActive) {
            verifyOfficerPasswordIfReplacingActive(actor, officerPassword);
        }
        return activateBatchInternalOptimized(batchId);
    }

    /**
     * High-performance atomic batch activation:
     * 1. Pre-loads all existing students & user_accounts in 2 bulk queries (zero N+1 lookups).
     * 2. Pre-computes BCrypt password hashes ONLY for brand-new student accounts in parallel
     *    OUTSIDE the write transaction (eliminating 30s+ transaction lock time!).
     * 3. Executes the entire upsert, deactivation, and ACTIVE batch swap in ONE atomic transaction
     *    using saveAll() + Hibernate JDBC batching. If anything fails, the previous ACTIVE batch stays intact.
     * 4. Never deletes any student or historical exam data.
     */
    private MasterSheetDto.UploadReportResponse activateBatchInternalOptimized(Long batchId) {
        updateStage(batchId, "PROVISIONING_ACCOUNTS", 0, 72);

        List<MasterSheetRecord> records = recordRepository.findByBatchIdOrderByRowNumberAsc(batchId);
        List<MasterSheetRecord> validRecords = records.stream()
                .filter(r -> r.getValidationStatus() == MasterSheetValidationStatus.VALID)
                .toList();
        if (validRecords.isEmpty()) {
            throw new BadRequestException("Cannot activate master sheet batch with zero valid student records.");
        }

        // Snapshot existing accounts/students to identify genuinely NEW emails that need BCrypt hashing
        Set<String> existingEmails = new HashSet<>();
        Set<String> existingCodes = new HashSet<>();
        for (Student s : studentRepository.findAll()) {
            if (s.getEmail() != null) existingEmails.add(s.getEmail().trim().toLowerCase(Locale.ROOT));
            if (s.getStudentCode() != null) existingCodes.add(s.getStudentCode().trim().toUpperCase(Locale.ROOT));
        }
        Set<String> existingAccountEmails = new HashSet<>();
        Set<Long> existingAccountStudentIds = new HashSet<>();
        for (UserAccount ua : userAccountRepository.findAll()) {
            if (ua.getEmail() != null) existingAccountEmails.add(ua.getEmail().trim().toLowerCase(Locale.ROOT));
            if (ua.getStudentId() != null) existingAccountStudentIds.add(ua.getStudentId());
        }

        // Determine emails needing brand-new BCrypt password hashes (parallel CPU work outside DB transaction)
        List<String> newEmailsToHash = validRecords.stream()
                .map(MasterSheetAuthorizationService::resolveAuthoritativeCollegeEmail)
                .filter(email -> !email.isEmpty())
                .distinct()
                .filter(email -> !existingAccountEmails.contains(email))
                .toList();

        Map<String, String> precomputedHashes = new java.util.concurrent.ConcurrentHashMap<>();
        if (!newEmailsToHash.isEmpty()) {
            newEmailsToHash.parallelStream().forEach(normEmail -> {
                String rawInitial = deriveInitialPasswordFromEmail(normEmail);
                precomputedHashes.put(normEmail, passwordEncoder.encode(rawInitial));
            });
        }

        updateStage(batchId, "ACTIVATING", validRecords.size(), 88);

        // Single atomic DB transaction for the entire replacement
        transactionTemplate.executeWithoutResult(status -> {
            MasterSheetBatch batch = batchRepository.findById(batchId)
                    .orElseThrow(() -> new ResourceNotFoundException("Master sheet batch not found: " + batchId));
            List<MasterSheetRecord> txRecords = recordRepository.findByBatchIdOrderByRowNumberAsc(batchId);

            // Bulk-load existing students into lookup maps
            List<Student> allStudents = studentRepository.findAll();
            Map<String, Student> studentByCode = new HashMap<>(allStudents.size() * 2);
            Map<String, Student> studentByEmail = new HashMap<>(allStudents.size() * 2);
            for (Student s : allStudents) {
                if (s.getStudentCode() != null) studentByCode.put(s.getStudentCode().trim().toUpperCase(Locale.ROOT), s);
                if (s.getEmail() != null) studentByEmail.put(s.getEmail().trim().toLowerCase(Locale.ROOT), s);
            }

            // Bulk-load existing user accounts into lookup maps
            List<UserAccount> allAccounts = userAccountRepository.findAll();
            Map<Long, UserAccount> accountByStudentId = new HashMap<>(allAccounts.size() * 2);
            Map<String, UserAccount> accountByEmail = new HashMap<>(allAccounts.size() * 2);
            for (UserAccount ua : allAccounts) {
                if (ua.getStudentId() != null) accountByStudentId.put(ua.getStudentId(), ua);
                if (ua.getEmail() != null) accountByEmail.put(ua.getEmail().trim().toLowerCase(Locale.ROOT), ua);
            }

            // Archive every other ACTIVE batch inside the same atomic transaction
            for (MasterSheetBatch prev : batchRepository.findByStatus(BatchStatus.ACTIVE)) {
                if (!prev.getId().equals(batch.getId())) {
                    prev.setStatus(BatchStatus.ARCHIVED);
                    batchRepository.save(prev);
                }
            }

            List<Student> studentsToSave = new ArrayList<>();
            List<MasterSheetRecord> recordsToSave = new ArrayList<>();
            List<MasterSheetRecord> validToLink = new ArrayList<>();
            List<Student> linkedStudentsOrder = new ArrayList<>();

            for (MasterSheetRecord rec : txRecords) {
                if (rec.getValidationStatus() != MasterSheetValidationStatus.VALID) {
                    continue;
                }
                String normEmail = MasterSheetAuthorizationService.resolveAuthoritativeCollegeEmail(rec);
                if (normEmail.isEmpty()) {
                    rec.setValidationStatus(MasterSheetValidationStatus.INVALID);
                    rec.setValidationMessage("Missing College Email (Personal Email cannot be substituted).");
                    recordsToSave.add(rec);
                    continue;
                }
                String cleanCode = rec.getStudentCode().trim();
                String codeKey = cleanCode.toUpperCase(Locale.ROOT);

                Student byCode = studentByCode.get(codeKey);
                Student byEmail = studentByEmail.get(normEmail);
                if (byCode != null && byEmail != null && !Objects.equals(byCode.getId(), byEmail.getId())) {
                    rec.setValidationStatus(MasterSheetValidationStatus.DUPLICATE);
                    rec.setValidationMessage("Roll Number and College Email belong to two different existing students.");
                    recordsToSave.add(rec);
                    continue;
                }

                Student student = byCode != null ? byCode : (byEmail != null ? byEmail : new Student());
                // Remove old keys if email/code changed for an existing student
                if (student.getStudentCode() != null && !student.getStudentCode().trim().equalsIgnoreCase(cleanCode)) {
                    studentByCode.remove(student.getStudentCode().trim().toUpperCase(Locale.ROOT));
                }
                if (student.getEmail() != null && !student.getEmail().trim().equalsIgnoreCase(normEmail)) {
                    studentByEmail.remove(student.getEmail().trim().toLowerCase(Locale.ROOT));
                }

                student.setStudentCode(cleanCode);
                student.setSerialNumber(rec.getSerialNumber());
                student.setFullName(rec.getFullName());
                student.setEmail(normEmail);
                student.setCollegeEmail(normEmail);
                student.setPersonalEmail(rec.getPersonalEmail());
                student.setPhone(truncate(rec.getPhone(), 24));
                student.setDepartment(rec.getDepartment());
                student.setBranch(rec.getBranch());
                student.setYearOfStudy(rec.getYearOfStudy());
                student.setCgpa(rec.getCgpa());
                student.setActiveBacklogs(rec.getActiveBacklogs());
                student.setBacklogsHistory(rec.getBacklogsHistory());
                student.setGraduationBatch(rec.getGraduationBatch());
                student.setTenthScore(rec.getTenthScore());
                student.setTwelfthScore(rec.getTwelfthScore());
                student.setGender(rec.getGender());
                student.setPwd(Boolean.TRUE.equals(rec.getPwd()));
                student.setExtraAttributesJson(rec.getExtraAttributesJson());
                student.setMasterSheetBatchId(batch.getId());
                student.setActive(true);

                studentByCode.put(codeKey, student);
                studentByEmail.put(normEmail, student);
                studentsToSave.add(student);
                validToLink.add(rec);
                linkedStudentsOrder.add(student);
            }

            // Bulk-save all students first so newly inserted rows receive IDs
            studentRepository.saveAll(studentsToSave);
            studentRepository.flush();

            Set<Long> activeBatchStudentIds = new HashSet<>(linkedStudentsOrder.size() * 2);
            List<UserAccount> accountsToSave = new ArrayList<>();

            for (int i = 0; i < validToLink.size(); i++) {
                MasterSheetRecord rec = validToLink.get(i);
                Student savedStudent = linkedStudentsOrder.get(i);
                activeBatchStudentIds.add(savedStudent.getId());
                rec.setLinkedStudentId(savedStudent.getId());
                recordsToSave.add(rec);

                String normEmail = savedStudent.getEmail().trim().toLowerCase(Locale.ROOT);
                UserAccount existingAcc = accountByStudentId.get(savedStudent.getId());
                if (existingAcc == null) {
                    existingAcc = accountByEmail.get(normEmail);
                }

                if (existingAcc != null) {
                    if ("STUDENT".equals(existingAcc.getRole())) {
                        existingAcc.setFullName(savedStudent.getFullName());
                        existingAcc.setDepartment(savedStudent.getDepartment());
                        existingAcc.setStudentId(savedStudent.getId());
                        if (!normEmail.equalsIgnoreCase(existingAcc.getEmail())) {
                            UserAccount other = accountByEmail.get(normEmail);
                            if (other == null || Objects.equals(other.getId(), existingAcc.getId())) {
                                accountByEmail.remove(existingAcc.getEmail().trim().toLowerCase(Locale.ROOT));
                                existingAcc.setEmail(normEmail);
                                accountByEmail.put(normEmail, existingAcc);
                            }
                        }
                        // Preserve existing password hash & mustChangePassword state strictly!
                        existingAcc.setEmailVerified(true);
                        existingAcc.setActive(true);
                        existingAcc.setPasswordSetupRequired(false);
                        accountByStudentId.put(savedStudent.getId(), existingAcc);
                        accountsToSave.add(existingAcc);
                    }
                } else {
                    String hashed = precomputedHashes.computeIfAbsent(
                            normEmail,
                            e -> passwordEncoder.encode(deriveInitialPasswordFromEmail(e))
                    );
                    UserAccount acc = new UserAccount();
                    acc.setEmail(normEmail);
                    acc.setPasswordHash(hashed);
                    acc.setRole("STUDENT");
                    acc.setFullName(savedStudent.getFullName());
                    acc.setDepartment(savedStudent.getDepartment());
                    acc.setStudentId(savedStudent.getId());
                    acc.setEmailVerified(true);
                    acc.setActive(true);
                    acc.setPasswordSetupRequired(false);
                    acc.setMustChangePassword(true);
                    accountByStudentId.put(savedStudent.getId(), acc);
                    accountByEmail.put(normEmail, acc);
                    accountsToSave.add(acc);
                }
            }

            // Synchronize access revocation: deactivate absent students & their accounts WITHOUT deleting any row!
            List<Student> studentsToDeactivate = new ArrayList<>();
            for (Student s : allStudents) {
                if (s.getId() != null && !activeBatchStudentIds.contains(s.getId())) {
                    if (Boolean.TRUE.equals(s.getActive())) {
                        s.setActive(false);
                        studentsToDeactivate.add(s);
                    }
                    UserAccount acc = accountByStudentId.get(s.getId());
                    if (acc == null && s.getEmail() != null) {
                        acc = accountByEmail.get(s.getEmail().trim().toLowerCase(Locale.ROOT));
                    }
                    if (acc != null && "STUDENT".equals(acc.getRole()) && Boolean.TRUE.equals(acc.getActive())) {
                        acc.setActive(false);
                        accountsToSave.add(acc);
                    }
                }
            }

            if (!studentsToDeactivate.isEmpty()) {
                studentRepository.saveAll(studentsToDeactivate);
            }
            if (!accountsToSave.isEmpty()) {
                userAccountRepository.saveAll(accountsToSave);
            }
            if (!recordsToSave.isEmpty()) {
                recordRepository.saveAll(recordsToSave);
            }

            int finalDuplicate = (int) txRecords.stream().filter(r -> r.getValidationStatus() == MasterSheetValidationStatus.DUPLICATE).count();
            int finalInvalid = (int) txRecords.stream().filter(r -> r.getValidationStatus() == MasterSheetValidationStatus.INVALID).count();
            int finalValid = (int) txRecords.stream().filter(r -> r.getValidationStatus() == MasterSheetValidationStatus.VALID).count();

            batch.setValidRows(finalValid);
            batch.setDuplicateRows(finalDuplicate);
            batch.setInvalidRows(finalInvalid);
            batch.setFailedRows(finalDuplicate + finalInvalid);
            batch.setSavedRows(validToLink.size());
            batch.setProcessedRows(txRecords.size());
            batch.setProgressPercent(100);
            batch.setProcessingStage("COMPLETED");
            batch.setErrorMessage(null);
            batch.setStatus(BatchStatus.ACTIVE);
            batch.setActivatedAt(LocalDateTime.now());
            batch.setValidationReportJson(buildCompactSummaryJson(txRecords.size(), finalValid, finalDuplicate, finalInvalid));
            batchRepository.save(batch);
        });
        masterSheetAuthService.invalidateCache();

        return getBatchReport(batchId);
    }

    private void verifyOfficerPasswordIfReplacingActive(AuthenticatedUser actor, String officerPassword) {
        boolean hasActive = batchRepository.findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE).isPresent();
        if (!hasActive || actor == null) {
            return;
        }
        if (!notBlank(officerPassword)) {
            throw new ForbiddenException("Officer password confirmation is required to replace the currently active Master Sheet.");
        }
        UserAccount officer = userAccountRepository.findByEmailIgnoreCase(actor.email())
                .orElseThrow(() -> new ForbiddenException("Authenticated officer account not found."));
        if (!passwordEncoder.matches(officerPassword, officer.getPasswordHash())) {
            throw new ForbiddenException("Incorrect officer password. Active Master Sheet was not replaced.");
        }
    }

    private void updateStage(Long batchId, String stage, int processedRows, int progressPercent) {
        transactionTemplate.executeWithoutResult(st -> batchRepository.findById(batchId).ifPresent(b -> {
            b.setProcessingStage(stage);
            if (processedRows > 0) b.setProcessedRows(processedRows);
            b.setProgressPercent(progressPercent);
            batchRepository.save(b);
        }));
    }

    private void markBatchFailed(Long batchId, String message) {
        transactionTemplate.executeWithoutResult(st -> batchRepository.findById(batchId).ifPresent(b -> {
            if (b.getStatus() != BatchStatus.ACTIVE) {
                b.setStatus(BatchStatus.FAILED);
            }
            b.setProcessingStage("FAILED");
            b.setErrorMessage(truncate(message, 1000));
            batchRepository.save(b);
        }));
    }

    private String computeSha256(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception ex) {
            return UUID.randomUUID().toString().replace("-", "");
        }
    }

    private String buildCompactSummaryJson(int total, int valid, int dup, int invalid) {
        return "{\"total\":" + total + ",\"valid\":" + valid + ",\"duplicate\":" + dup + ",\"invalid\":" + invalid + "}";
    }

    public static String deriveInitialPasswordFromEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new BadRequestException("Cannot derive initial password from blank email.");
        }
        String norm = email.trim().toLowerCase(Locale.ROOT);
        int atIdx = norm.indexOf('@');
        if (atIdx <= 0) {
            throw new BadRequestException("Invalid email format for initial password derivation: " + norm);
        }
        return norm.substring(0, atIdx);
    }

    private String resolveSerialNumber(String rawSerial, int rowSeqNumber) {
        if (!notBlank(rawSerial) || MasterSheetColumnMapper.isFormulaLike(rawSerial)) {
            return String.valueOf(rowSeqNumber);
        }
        String trimmed = rawSerial.trim();
        try {
            BigDecimal bd = new BigDecimal(trimmed);
            if (bd.stripTrailingZeros().scale() <= 0) {
                return String.valueOf(bd.longValueExact());
            }
        } catch (Exception ignored) {
        }
        return trimmed;
    }

    private BigDecimal parseFlexibleCgpa(String raw, Map<String, String> extras, List<String> warnings) {
        if (!notBlank(raw)) return null;
        String cleaned = raw.trim().replace("%", "").trim();
        try {
            BigDecimal val = new BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP);
            if (val.compareTo(BigDecimal.ZERO) < 0 || val.compareTo(new BigDecimal("100.00")) > 0) {
                extras.put("CGPA (Original)", raw.trim());
                warnings.add("CGPA out of range: " + raw.trim());
                return null;
            }
            if (val.compareTo(new BigDecimal("10.00")) > 0) {
                extras.put("CGPA (Original)", raw.trim());
                warnings.add("CGPA entered as percentage: " + raw.trim());
            }
            return val;
        } catch (NumberFormatException ex) {
            extras.put("CGPA (Original)", raw.trim());
            warnings.add("Non-numeric CGPA preserved: " + raw.trim());
            return null;
        }
    }

    private Integer parseFlexibleActiveBacklogs(String raw, Map<String, String> extras, List<String> warnings) {
        if (!notBlank(raw)) return null;
        String val = raw.trim();
        // Clean common typos like trailing apostrophe "0'" or letter "O" for zero
        String cleaned = val.replace("'", "").replace("\"", "").trim();
        String lower = cleaned.toLowerCase(Locale.ROOT);
        if (Set.of("o", "nil", "none", "no", "na", "n/a", "-", "zero").contains(lower)) {
            return 0;
        }
        try {
            BigDecimal bd = new BigDecimal(cleaned);
            if (bd.stripTrailingZeros().scale() <= 0) {
                int parsed = bd.intValueExact();
                if (parsed >= 0 && parsed <= 100) {
                    return parsed;
                }
            }
        } catch (Exception ignored) {
        }
        // Preserve full raw remarks in extra metadata and extract leading/explicit count if unambiguous
        extras.put("Active Backlogs (Remarks)", val);
        warnings.add("Active Backlogs remark preserved");
        if (lower.contains("no active backlog") || lower.contains("might be 0")) {
            return 0;
        }
        java.util.regex.Matcher leadingDigit = Pattern.compile("^(\\d{1,2})\\b").matcher(cleaned);
        if (leadingDigit.find()) {
            return Integer.parseInt(leadingDigit.group(1));
        }
        return null;
    }

    private String normalizeFlexibleGender(String raw) {
        if (!notBlank(raw)) return null;
        String val = raw.trim().toLowerCase(Locale.ROOT);
        return switch (val) {
            case "m", "male" -> "Male";
            case "f", "female" -> "Female";
            case "o", "other", "non-binary", "nonbinary" -> "Other";
            default -> raw.trim();
        };
    }

    private Boolean parseFlexiblePwd(String raw, Map<String, String> extras) {
        if (!notBlank(raw)) return null;
        String val = raw.trim().toLowerCase(Locale.ROOT);
        if (Set.of("yes", "true", "1", "y", "pwd").contains(val)) return true;
        if (Set.of("no", "false", "0", "n", "non-pwd", "nonpwd", "none", "na", "n/a", "-").contains(val)) return false;
        extras.put("PWD (Original)", raw.trim());
        return false;
    }

    private Integer parseFlexibleYear(String raw, List<String> warnings) {
        if (!notBlank(raw)) return null;
        String digits = raw.trim().replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return null;
        try {
            int parsed = Integer.parseInt(digits);
            if (parsed >= 1 && parsed <= 6) {
                return parsed;
            }
            warnings.add("Year out of range: " + raw.trim());
        } catch (NumberFormatException ignored) {
        }
        return null;
    }

    private Map<String, String> extractExtraAttributesMap(
            Row headerRow,
            Row row,
            MasterSheetColumnMapper.ColumnMapping mapping,
            DataFormatter formatter,
            FormulaEvaluator evaluator
    ) {
        Set<Integer> used = new HashSet<>(mapping.fieldToColumnIndex().values());
        Map<String, String> extras = new LinkedHashMap<>();
        for (int c = 0; c < headerRow.getLastCellNum(); c++) {
            if (used.contains(c)) continue;
            Cell hc = headerRow.getCell(c);
            String key = hc != null ? formatter.formatCellValue(hc).trim().replaceAll("\\s+", " ") : "";
            if (key.isEmpty()) continue;
            String val = MasterSheetColumnMapper.readCellValueSafely(row.getCell(c), formatter, evaluator);
            if (val != null && !val.isEmpty()) {
                extras.put(key, val);
            }
        }
        return extras;
    }

    private String serializeObjectQuietly(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return null;
        }
    }

    private Map<String, String> deserializeStringMap(String json) {
        if (!notBlank(json)) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private Map<String, Object> deserializeObjectMap(String json) {
        if (!notBlank(json)) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private MasterSheetDto.BatchSummaryResponse toSummary(MasterSheetBatch b) {
        return new MasterSheetDto.BatchSummaryResponse(
                b.getId(), b.getJobId(), b.getBatchName(), b.getOriginalFilename(), b.getStatus(),
                b.getProcessingStage(),
                b.getProcessedRows() != null ? b.getProcessedRows() : 0,
                b.getProgressPercent() != null ? b.getProgressPercent() : 0,
                b.getErrorMessage(),
                b.getTotalRows(), b.getValidRows(), b.getSavedRows(), b.getFailedRows(),
                b.getDuplicateRows(), b.getInvalidRows(),
                deserializeObjectMap(b.getColumnMappingJson()),
                b.getUploadedByEmail(),
                b.getCreatedAt(), b.getActivatedAt()
        );
    }

    private MasterSheetDto.UploadReportResponse toUploadReport(MasterSheetBatch b, List<MasterSheetRecord> records) {
        return new MasterSheetDto.UploadReportResponse(
                b.getId(), b.getJobId(), b.getBatchName(), b.getOriginalFilename(), b.getStatus(),
                b.getProcessingStage(),
                b.getProcessedRows() != null ? b.getProcessedRows() : 0,
                b.getProgressPercent() != null ? b.getProgressPercent() : 0,
                b.getErrorMessage(),
                b.getTotalRows(), b.getValidRows(), b.getSavedRows(), b.getFailedRows(),
                b.getDuplicateRows(), b.getInvalidRows(),
                deserializeObjectMap(b.getColumnMappingJson()),
                records.stream().map(this::toRowReport).toList(),
                b.getCreatedAt(), b.getActivatedAt()
        );
    }

    private MasterSheetDto.JobStatusResponse toJobStatus(MasterSheetBatch b, boolean reusedExisting) {
        return new MasterSheetDto.JobStatusResponse(
                b.getId(), b.getJobId(), b.getBatchName(), b.getOriginalFilename(), b.getStatus(),
                b.getProcessingStage(),
                b.getProcessedRows() != null ? b.getProcessedRows() : 0,
                b.getTotalRows() != null ? b.getTotalRows() : 0,
                b.getValidRows() != null ? b.getValidRows() : 0,
                b.getSavedRows() != null ? b.getSavedRows() : 0,
                b.getFailedRows() != null ? b.getFailedRows() : 0,
                b.getDuplicateRows() != null ? b.getDuplicateRows() : 0,
                b.getInvalidRows() != null ? b.getInvalidRows() : 0,
                b.getProgressPercent() != null ? b.getProgressPercent() : 0,
                b.getErrorMessage(),
                reusedExisting,
                b.getFileSha256(),
                b.getCreatedAt(), b.getUpdatedAt(), b.getActivatedAt()
        );
    }

    private MasterSheetDto.RowValidationReport toRowReport(MasterSheetRecord r) {
        return new MasterSheetDto.RowValidationReport(
                r.getRowNumber(), r.getSerialNumber(), r.getFullName(), r.getStudentCode(), r.getEmail(),
                r.getBranch(), r.getDepartment(), r.getCgpa(),
                r.getActiveBacklogs(), r.getBacklogsHistory(), r.getGraduationBatch(),
                r.getTenthScore(), r.getTwelfthScore(),
                r.getGender(), r.getPwd(),
                deserializeStringMap(r.getExtraAttributesJson()),
                r.getValidationStatus(), r.getValidationMessage()
        );
    }

    private static String safeError(Exception ex) {
        String msg = ex.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : ex.getClass().getSimpleName();
    }

    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static String trimOrNull(String s) {
        return notBlank(s) ? s.trim() : null;
    }

    private static String truncate(String s, int maxLen) {
        if (!notBlank(s)) return null;
        String t = s.trim();
        return t.length() <= maxLen ? t : t.substring(0, maxLen);
    }
}
