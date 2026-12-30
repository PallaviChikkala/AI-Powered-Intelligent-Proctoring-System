package com.university.proctoring.repository;

import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.entity.enums.MasterSheetValidationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MasterSheetRecordRepository extends JpaRepository<MasterSheetRecord, Long> {
    List<MasterSheetRecord> findByBatchIdOrderByRowNumberAsc(Long batchId);
    List<MasterSheetRecord> findByBatchIdAndValidationStatusOrderByRowNumberAsc(Long batchId, MasterSheetValidationStatus status);

    @Query("""
        SELECT r FROM MasterSheetRecord r
        JOIN r.batch b
        WHERE b.status = :batchStatus
          AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
          AND LOWER(r.email) = LOWER(:email)
    """)
    Optional<MasterSheetRecord> findValidRecordInActiveBatchByEmail(
            @Param("batchStatus") BatchStatus batchStatus,
            @Param("email") String email
    );

    @Query("""
        SELECT r FROM MasterSheetRecord r
        JOIN r.batch b
        WHERE b.status = :batchStatus
          AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
          AND UPPER(r.studentCode) = UPPER(:studentCode)
    """)
    Optional<MasterSheetRecord> findValidRecordInActiveBatchByCode(
            @Param("batchStatus") BatchStatus batchStatus,
            @Param("studentCode") String studentCode
    );

    @Query("""
        SELECT r FROM MasterSheetRecord r
        WHERE r.batch.id = :batchId
          AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
          AND LOWER(r.email) = LOWER(:email)
          AND UPPER(r.studentCode) = UPPER(:studentCode)
    """)
    Optional<MasterSheetRecord> findValidRecordInBatchByEmailAndCode(
            @Param("batchId") Long batchId,
            @Param("email") String email,
            @Param("studentCode") String studentCode
    );

    @Query("""
        SELECT r FROM MasterSheetRecord r
        WHERE r.batch.id = :batchId
          AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
          AND UPPER(TRIM(r.studentCode)) = UPPER(TRIM(:studentCode))
    """)
    Optional<MasterSheetRecord> findValidRecordInBatchByCode(
            @Param("batchId") Long batchId,
            @Param("studentCode") String studentCode
    );

    @Query("""
        SELECT r FROM MasterSheetRecord r
        WHERE r.batch.id = :batchId
          AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
          AND r.personalEmail IS NOT NULL
          AND LOWER(TRIM(r.personalEmail)) = LOWER(TRIM(:personalEmail))
    """)
    List<MasterSheetRecord> findValidRecordsInBatchByPersonalEmail(
            @Param("batchId") Long batchId,
            @Param("personalEmail") String personalEmail
    );

    @Query("""
        SELECT r.email, r.studentCode FROM MasterSheetRecord r
        WHERE r.batch.id = :batchId
          AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
    """)
    List<Object[]> findValidEmailAndCodePairsByBatchId(@Param("batchId") Long batchId);

    @Query("""
        SELECT COUNT(DISTINCT s.id) FROM Student s, MasterSheetRecord r
        WHERE s.active = true
          AND s.masterSheetBatchId = :batchId
          AND r.batch.id = :batchId
          AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
          AND LOWER(TRIM(r.email)) = LOWER(TRIM(s.email))
          AND UPPER(TRIM(r.studentCode)) = UPPER(TRIM(s.studentCode))
    """)
    long countAuthorizedActiveStudentsInBatch(@Param("batchId") Long batchId);
}
