package com.university.proctoring.repository;

import com.university.proctoring.entity.FaceVerificationLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FaceVerificationLogRepository extends JpaRepository<FaceVerificationLog, Long> {
    List<FaceVerificationLog> findByStudentIdAndExaminationIdOrderByCreatedAtDesc(Long studentId, Long examinationId);
    List<FaceVerificationLog> findByExaminationIdOrderByCreatedAtDesc(Long examinationId);
    void deleteByExaminationId(Long examinationId);

    @Query("SELECT l FROM FaceVerificationLog l JOIN FETCH l.student JOIN FETCH l.examination "
            + "WHERE (:examinationId IS NULL OR l.examination.id = :examinationId) "
            + "AND (:studentId IS NULL OR l.student.id = :studentId) "
            + "ORDER BY l.createdAt DESC")
    List<FaceVerificationLog> searchLogs(@Param("examinationId") Long examinationId, @Param("studentId") Long studentId);
}
