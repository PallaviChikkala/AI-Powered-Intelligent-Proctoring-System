package com.university.proctoring.repository;

import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.enums.AttemptStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ExamAttemptRepository extends JpaRepository<ExamAttempt, Long> {
    List<ExamAttempt> findByStudentIdOrderByStartedAtDesc(Long studentId);
    List<ExamAttempt> findByExaminationIdOrderByStartedAtDesc(Long examinationId);
    List<ExamAttempt> findByStatusOrderByStartedAtDesc(AttemptStatus status);
    Optional<ExamAttempt> findTopByExaminationIdAndStudentIdOrderByAttemptNumberDesc(Long examinationId, Long studentId);
    Optional<ExamAttempt> findByExaminationIdAndStudentIdAndStatus(Long examinationId, Long studentId, AttemptStatus status);

    @Query("SELECT a FROM ExamAttempt a JOIN FETCH a.student JOIN FETCH a.examination WHERE a.status = 'IN_PROGRESS' ORDER BY a.startedAt DESC")
    List<ExamAttempt> findActiveAttemptsWithDetails();

    @Query("SELECT a FROM ExamAttempt a WHERE a.status = 'IN_PROGRESS' AND (a.expiresAt <= :now OR a.examination.endTime <= :now)")
    List<ExamAttempt> findExpiredInProgressAttempts(@Param("now") LocalDateTime now);

    @Query("SELECT a FROM ExamAttempt a WHERE a.examination.id = :examId AND a.status = 'IN_PROGRESS'")
    List<ExamAttempt> findInProgressByExaminationId(@Param("examId") Long examId);

    long countByStatus(AttemptStatus status);
    boolean existsByStudentId(Long studentId);
    boolean existsByExaminationIdAndStatus(Long examinationId, AttemptStatus status);
    void deleteByExaminationId(Long examinationId);
}
