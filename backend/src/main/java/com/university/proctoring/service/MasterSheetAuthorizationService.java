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
        Optional<Student> studentOpt = studentRepository.findById(acc.getStudentId());
        if (studentOpt.isEmpty()) {
            return false;
        }
        Student student = studentOpt.get();
        if (student.getEmail() == null || !student.getEmail().trim().equalsIgnoreCase(acc.getEmail().trim())) {
            return false;
        }
        return isStudentEntityAuthorized(student);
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
        Optional<MasterSheetRecord> recordOpt = recordRepository.findValidRecordInBatchByEmailAndCode(
                activeBatch.getId(),
                student.getEmail().trim(),
                student.getStudentCode().trim()
        );
        return recordOpt.isPresent();
    }
}
