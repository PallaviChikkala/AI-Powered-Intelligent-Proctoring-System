package com.university.proctoring.repository;

import com.university.proctoring.entity.ScreenShareSession;
import com.university.proctoring.entity.enums.ScreenShareStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ScreenShareSessionRepository extends JpaRepository<ScreenShareSession, Long> {
    Optional<ScreenShareSession> findBySessionToken(String sessionToken);
    Optional<ScreenShareSession> findTopByStudentIdAndExaminationIdOrderByIdDesc(Long studentId, Long examinationId);
    List<ScreenShareSession> findByStudentIdAndExaminationIdAndStatusIn(Long studentId, Long examinationId, List<ScreenShareStatus> statuses);
    List<ScreenShareSession> findByStatusAndLastHeartbeatAtBefore(ScreenShareStatus status, LocalDateTime cutoff);
    List<ScreenShareSession> findByAttemptId(Long attemptId);
    boolean existsByStudentId(Long studentId);
    void deleteByExaminationId(Long examinationId);
    void deleteByAttemptIdIn(List<Long> attemptIds);
}
