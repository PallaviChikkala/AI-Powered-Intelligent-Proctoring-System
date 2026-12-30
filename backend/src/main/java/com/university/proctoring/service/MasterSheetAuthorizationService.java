package com.university.proctoring.service;

import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.repository.MasterSheetBatchRepository;
import com.university.proctoring.repository.MasterSheetRecordRepository;
import com.university.proctoring.repository.StudentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;

/**
 * Single unambiguous authoritative rule for student login and API access eligibility.
 *
 * A student is authorized IF AND ONLY IF:
 *   1. An authoritative ACTIVE Master Sheet batch exists (most recently activated ACTIVE batch).
 *   2. The student account has active=true, emailVerified=true, role=STUDENT, and a linked Student record.
 *   3. The linked Student has active=true and masterSheetBatchId matching that authoritative batch.
 *   4. A VALID MasterSheetRecord exists in that exact authoritative batch whose normalized email
 *      AND normalized roll number / student code both match the Student record and UserAccount.
 *
 * Archived batches, seeded accounts, old imports, or manually created accounts NEVER bypass this check.
 */
@Service
public class MasterSheetAuthorizationService {

    private static final long AUTH_CACHE_TTL_MS = 5_000L;

    private record CachedAuth(boolean allowed, long expiresAtMs) {}

    private final java.util.concurrent.ConcurrentHashMap<String, CachedAuth> authCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    private final MasterSheetBatchRepository batchRepository;
    private final MasterSheetRecordRepository recordRepository;
    private final StudentRepository studentRepository;

    public MasterSheetAuthorizationService(
            MasterSheetBatchRepository batchRepository,
            MasterSheetRecordRepository recordRepository,
            StudentRepository studentRepository
    ) {
        this.batchRepository = batchRepository;
        this.recordRepository = recordRepository;
        this.studentRepository = studentRepository;
    }

    /**
     * Immediately purges cached authorization decisions (invoked whenever an officer
     * replaces, updates, or resets the active Master Sheet so revocations take effect instantly).
     */
    public void invalidateCache() {
        this.authCache.clear();
    }

    @Transactional(readOnly = true)
    public Optional<MasterSheetBatch> getAuthoritativeActiveBatch() {
        return batchRepository.findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public Optional<Long> getAuthoritativeActiveBatchId() {
        return getAuthoritativeActiveBatch().map(MasterSheetBatch::getId);
    }

    @Transactional(readOnly = true)
    public java.util.Set<String> getNormalizedActiveRollNumbers() {
        return getAuthoritativeActiveBatch()
                .map(batch -> recordRepository.findValidEmailAndCodePairsByBatchId(batch.getId()).stream()
                        .map(row -> row[1] != null ? normalizeCode(String.valueOf(row[1])) : "")
                        .filter(s -> !s.isEmpty())
                        .collect(java.util.stream.Collectors.toSet()))
                .orElseGet(java.util.Set::of);
    }

    public static String normalizeCode(String raw) {
        if (raw == null) return "";
        return raw.trim().replaceAll("\\s+", "").toUpperCase(java.util.Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public long countAuthorizedActiveStudents() {
        return getAuthoritativeActiveBatch()
                .map(batch -> recordRepository.countAuthorizedActiveStudentsInBatch(batch.getId()))
                .orElse(0L);
    }

    @Transactional(readOnly = true)
    public boolean isStudentAccountAuthorized(UserAccount acc) {
        if (acc == null || !"STUDENT".equalsIgnoreCase(acc.getRole())) {
            return false;
        }
        if (!Boolean.TRUE.equals(acc.getActive()) || !Boolean.TRUE.equals(acc.getEmailVerified())) {
            return false;
        }
        if (acc.getStudentId() == null || acc.getEmail() == null || acc.getEmail().isBlank()) {
            return false;
        }
        Optional<Long> activeBatchIdOpt = getAuthoritativeActiveBatchId();
        if (activeBatchIdOpt.isEmpty()) {
            return false;
        }
        String key = activeBatchIdOpt.get() + "|" + acc.getStudentId() + "|" + acc.getEmail().trim().toLowerCase(java.util.Locale.ROOT);
        long now = System.currentTimeMillis();
        CachedAuth hit = authCache.get(key);
        if (hit != null && now < hit.expiresAtMs()) {
            return hit.allowed();
        }
        Optional<Student> studentOpt = studentRepository.findById(acc.getStudentId());
        if (studentOpt.isEmpty()) {
            authCache.put(key, new CachedAuth(false, now + AUTH_CACHE_TTL_MS));
            return false;
        }
        Student student = studentOpt.get();
        if (student.getEmail() == null || !student.getEmail().trim().equalsIgnoreCase(acc.getEmail().trim())) {
            authCache.put(key, new CachedAuth(false, now + AUTH_CACHE_TTL_MS));
            return false;
        }
        boolean allowed = isStudentEntityAuthorized(student);
        if (authCache.size() > 5_000) {
            authCache.clear();
        }
        authCache.put(key, new CachedAuth(allowed, now + AUTH_CACHE_TTL_MS));
        return allowed;
    }

    /**
     * Authoritative recipient lookup strictly by normalized roll number / studentCode
     * against VALID records in the currently ACTIVE Master Sheet batch.
     *
     * Never matches by name or email alone, and never falls back to archived batches
     * or stale Student table values.
     */
    @Transactional(readOnly = true)
    public Optional<MasterSheetRecord> findActiveMasterSheetRecordByRollNumber(Student student) {
        if (student == null || student.getStudentCode() == null || student.getStudentCode().isBlank()) {
            return Optional.empty();
        }
        return findActiveMasterSheetRecordByRollNumber(student.getStudentCode());
    }

    @Transactional(readOnly = true)
    public Optional<MasterSheetRecord> findActiveMasterSheetRecordByRollNumber(String studentCode) {
        String targetCode = normalizeCode(studentCode);
        if (targetCode.isEmpty()) {
            return Optional.empty();
        }
        Optional<MasterSheetBatch> activeBatchOpt = getAuthoritativeActiveBatch();
        if (activeBatchOpt.isEmpty()) {
            return Optional.empty();
        }
        Long activeBatchId = activeBatchOpt.get().getId();
        Optional<MasterSheetRecord> direct = recordRepository.findValidRecordInBatchByCode(
                activeBatchId,
                studentCode.trim()
        );
        if (direct.isPresent()) {
            return direct;
        }
        // Fallback for formatting differences such as embedded spaces in roll numbers
        return recordRepository.findByBatchIdAndValidationStatusOrderByRowNumberAsc(
                        activeBatchId,
                        com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
                ).stream()
                .filter(rec -> normalizeCode(rec.getStudentCode()).equals(targetCode))
                .findFirst();
    }

    /**
     * Returns the authoritative College Email for a Master Sheet record.
     * NEVER substitutes Personal Email when College Email is missing or invalid.
     * For legacy single-column sheets that only have generic `email` and no `personalEmail`
     * matching it, `email` is treated as the College Email.
     */
    public static String resolveAuthoritativeCollegeEmail(MasterSheetRecord rec) {
        if (rec == null) return "";
        if (rec.getCollegeEmail() != null && !rec.getCollegeEmail().isBlank()) {
            return rec.getCollegeEmail().trim().toLowerCase(java.util.Locale.ROOT);
        }
        String legacyEmail = rec.getEmail() != null ? rec.getEmail().trim().toLowerCase(java.util.Locale.ROOT) : "";
        String personal = rec.getPersonalEmail() != null ? rec.getPersonalEmail().trim().toLowerCase(java.util.Locale.ROOT) : "";
        if (legacyEmail.isEmpty()) {
            return "";
        }
        if (!personal.isEmpty() && legacyEmail.equals(personal)) {
            return "";
        }
        return legacyEmail;
    }

    /**
     * Returns true if the supplied email matches a student's Personal Email ONLY
     * (and is NOT the student's registered College Email) in the active Master Sheet
     * or student table.
     */
    @Transactional(readOnly = true)
    public boolean isPersonalEmailOnly(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) return false;
        String candidate = rawEmail.trim().toLowerCase(java.util.Locale.ROOT);
        Optional<MasterSheetBatch> activeBatchOpt = getAuthoritativeActiveBatch();
        if (activeBatchOpt.isPresent()) {
            Long batchId = activeBatchOpt.get().getId();
            java.util.List<MasterSheetRecord> matchedPersonal =
                    recordRepository.findValidRecordsInBatchByPersonalEmail(batchId, candidate);
            for (MasterSheetRecord rec : matchedPersonal) {
                String college = resolveAuthoritativeCollegeEmail(rec);
                if (!candidate.equalsIgnoreCase(college)) {
                    return true;
                }
            }
        }
        for (Student s : studentRepository.findByPersonalEmailIgnoreCase(candidate)) {
            String college = (s.getCollegeEmail() != null && !s.getCollegeEmail().isBlank())
                    ? s.getCollegeEmail().trim().toLowerCase(java.util.Locale.ROOT)
                    : (s.getEmail() != null ? s.getEmail().trim().toLowerCase(java.util.Locale.ROOT) : "");
            if (!candidate.equalsIgnoreCase(college)) {
                return true;
            }
        }
        return false;
    }

    @Transactional(readOnly = true)
    public boolean isStudentEntityAuthorized(Student student) {
        if (student == null || !Boolean.TRUE.equals(student.getActive())) {
            return false;
        }
        if (student.getEmail() == null || student.getEmail().isBlank()
                || student.getStudentCode() == null || student.getStudentCode().isBlank()) {
            return false;
        }
        Optional<MasterSheetBatch> activeBatchOpt = getAuthoritativeActiveBatch();
        if (activeBatchOpt.isEmpty()) {
            return false;
        }
        MasterSheetBatch activeBatch = activeBatchOpt.get();
        if (!Objects.equals(student.getMasterSheetBatchId(), activeBatch.getId())) {
            return false;
        }
        Optional<MasterSheetRecord> recordOpt = findActiveMasterSheetRecordByRollNumber(student);
        if (recordOpt.isEmpty()) {
            return false;
        }
        MasterSheetRecord rec = recordOpt.get();
        String authoritativeCollege = resolveAuthoritativeCollegeEmail(rec);
        if (authoritativeCollege.isEmpty()) {
            return false;
        }
        String studentLoginEmail = student.getEmail().trim().toLowerCase(java.util.Locale.ROOT);
        String studentPersonal = student.getPersonalEmail() != null
                ? student.getPersonalEmail().trim().toLowerCase(java.util.Locale.ROOT) : "";
        if (!studentPersonal.isEmpty() && studentLoginEmail.equals(studentPersonal) && !studentLoginEmail.equals(authoritativeCollege)) {
            return false;
        }
        return studentLoginEmail.equalsIgnoreCase(authoritativeCollege);
    }
}
