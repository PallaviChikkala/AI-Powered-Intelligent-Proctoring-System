package com.university.proctoring.repository;

import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.enums.BatchStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MasterSheetBatchRepository extends JpaRepository<MasterSheetBatch, Long> {
    List<MasterSheetBatch> findAllByOrderByCreatedAtDesc();
    Optional<MasterSheetBatch> findFirstByStatusOrderByActivatedAtDesc(BatchStatus status);
    Optional<MasterSheetBatch> findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus status);
    Optional<MasterSheetBatch> findByJobId(String jobId);
    Optional<MasterSheetBatch> findByIdempotencyKey(String idempotencyKey);
    List<MasterSheetBatch> findByFileSha256OrderByCreatedAtDesc(String fileSha256);
    List<MasterSheetBatch> findByStatus(BatchStatus status);
}
