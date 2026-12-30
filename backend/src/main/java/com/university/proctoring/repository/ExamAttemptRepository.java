package com.university.proctoring.repository;

import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.enums.AttemptStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ExamAttemptRepository extends JpaRepository<ExamAttempt, Long> {
    List<ExamAttempt> findByStudentIdOrderByStartedAtDesc(Long studentId);
    List<ExamAttempt> findByExaminationIdOrderByStartedAtDesc(Long examinationId);
    List<ExamAttempt> findByStatusOrderByStartedAtDesc(AttemptStatus status);
    Optional<ExamAttempt> findTopByExaminationIdAndStudentIdOrderByAttemptNumberDesc(Long examinationId, Long studentId);
    Optional<ExamAttempt> findByExaminationIdAndStudentIdAndStatus(Long examinationId, Long studentId, AttemptStatus status);
    boolean existsByExaminationIdAndStudentIdAndStatusIn(Long examinationId, Long studentId, java.util.Collection<AttemptStatus> statuses);
    Optional<ExamAttempt> findFirstByExaminationIdAndStudentIdAndStatusInOrderByAttemptNumberDesc(Long examinationId, Long studentId, java.util.Collection<AttemptStatus> statuses);

    @Query("SELECT a FROM ExamAttempt a JOIN FETCH a.student JOIN FETCH a.examination WHERE a.id = :id")
    Optional<ExamAttempt> findByIdWithDetails(@Param("id") Long id);

    @Query("SELECT a FROM ExamAttempt a JOIN FETCH a.student JOIN FETCH a.examination WHERE a.status = 'IN_PROGRESS' ORDER BY a.startedAt DESC")
    List<ExamAttempt> findActiveAttemptsWithDetails();

    @Query("SELECT a FROM ExamAttempt a WHERE a.status = 'IN_PROGRESS' AND (a.expiresAt <= :now OR a.examination.endTime <= :now)")
    List<ExamAttempt> findExpiredInProgressAttempts(@Param("now") LocalDateTime now);

    @Query("SELECT a FROM ExamAttempt a WHERE a.examination.id = :examId AND a.status = 'IN_PROGRESS'")
    List<ExamAttempt> findInProgressByExaminationId(@Param("examId") Long examId);

    @Modifying
    @Transactional
    @Query("UPDATE ExamAttempt a SET "
            + "a.liveFaceCount = :faceCount, "
            + "a.liveFaceStatus = :faceStatus, "
            + "a.livePhoneDetected = :phoneDetected, "
            + "a.liveAdditionalPersonDetected = :additionalPerson, "
            + "a.liveGazeDirection = :gazeDir, "
            + "a.liveHeadPoseDirection = :headDir, "
            + "a.aiServiceStatus = :aiStatus, "
            + "a.aiLastAnalyzedAt = :now, "
            + "a.lastHeartbeatAt = :now, "
            + "a.cameraActive = true "
            + "WHERE a.id = :attemptId AND a.status = 'IN_PROGRESS'")
    int updateLiveAiTelemetry(
            @Param("attemptId") Long attemptId,
            @Param("faceCount") int faceCount,
            @Param("faceStatus") String faceStatus,
            @Param("phoneDetected") boolean phoneDetected,
            @Param("additionalPerson") boolean additionalPerson,
            @Param("gazeDir") String gazeDir,
            @Param("headDir") String headDir,
            @Param("aiStatus") String aiStatus,
            @Param("now") LocalDateTime now
    );

    @Modifying
    @Transactional
    @Query("UPDATE ExamAttempt a SET a.aiServiceStatus = 'UNAVAILABLE', a.aiLastAnalyzedAt = :now WHERE a.id = :attemptId AND a.status = 'IN_PROGRESS'")
    int markAiUnavailable(@Param("attemptId") Long attemptId, @Param("now") LocalDateTime now);

    long countByStatus(AttemptStatus status);
    boolean existsByStudentId(Long studentId);
    boolean existsByExaminationId(Long examinationId);
    boolean existsByExaminationIdAndStatus(Long examinationId, AttemptStatus status);
    void deleteByExaminationId(Long examinationId);
}
