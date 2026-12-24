package com.university.proctoring.repository;

import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.enums.ExamStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ExaminationRepository extends JpaRepository<Examination, Long> {
    Optional<Examination> findByExamCode(String examCode);
    boolean existsByExamCode(String examCode);
    List<Examination> findAllByOrderByStartTimeDesc();
    List<Examination> findByStatusOrderByStartTimeAsc(ExamStatus status);
    List<Examination> findByStatusIn(List<ExamStatus> statuses);

    @Query("""
        SELECT e FROM Examination e
        WHERE e.status IN (
            com.university.proctoring.entity.enums.ExamStatus.SCHEDULED,
            com.university.proctoring.entity.enums.ExamStatus.PUBLISHED
        )
        AND e.startTime <= :now
    """)
    List<Examination> findScheduledReadyToStartOrExpire(@Param("now") LocalDateTime now);

    @Query("""
        SELECT e FROM Examination e
        WHERE e.status = com.university.proctoring.entity.enums.ExamStatus.ACTIVE
        AND e.endTime <= :now
    """)
    List<Examination> findOngoingPastDeadline(@Param("now") LocalDateTime now);

    long countByStatus(ExamStatus status);
}
