package com.university.proctoring.repository;

import com.university.proctoring.entity.ResultEmailNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ResultEmailNotificationRepository extends JpaRepository<ResultEmailNotification, Long> {

    @Modifying
    @Query("UPDATE ResultEmailNotification n SET n.status = 'SENDING' WHERE n.id = :id AND n.status = 'PENDING'")
    int claimPendingForDelivery(@Param("id") Long id);

    Optional<ResultEmailNotification> findByExaminationIdAndStudentId(Long examinationId, Long studentId);

    @Query("""
        SELECT n FROM ResultEmailNotification n
        JOIN FETCH n.student s
        JOIN FETCH n.examination e
        LEFT JOIN FETCH n.result r
        WHERE n.id = :id
    """)
    Optional<ResultEmailNotification> findByIdWithDetails(@Param("id") Long id);

    @Query("""
        SELECT n FROM ResultEmailNotification n
        JOIN FETCH n.student s
        JOIN FETCH n.examination e
        LEFT JOIN FETCH n.result r
        WHERE e.id = :examId
        ORDER BY s.fullName ASC, n.id ASC
    """)
    List<ResultEmailNotification> findByExaminationIdWithDetails(@Param("examId") Long examId);

    @Query("""
        SELECT n FROM ResultEmailNotification n
        JOIN FETCH n.student s
        JOIN FETCH n.examination e
        WHERE e.id = :examId AND n.status IN :statuses
        ORDER BY n.id ASC
    """)
    List<ResultEmailNotification> findByExaminationIdAndStatusIn(
        @Param("examId") Long examId,
        @Param("statuses") Collection<String> statuses
    );

    void deleteByExaminationId(Long examinationId);
}
