package com.university.proctoring.repository;

import com.university.proctoring.entity.Violation;
import com.university.proctoring.entity.enums.ReviewStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface ViolationRepository extends JpaRepository<Violation, Long> {
    @Query("""
        SELECT v FROM Violation v
        JOIN FETCH v.student s
        JOIN FETCH v.examination e
        WHERE (:studentId IS NULL OR s.id = :studentId)
          AND (:examinationId IS NULL OR e.id = :examinationId)
          AND (:reviewStatus IS NULL OR v.reviewStatus = :reviewStatus)
          AND (:search IS NULL OR LOWER(s.fullName) LIKE LOWER(CONCAT('%', :search, '%'))
               OR LOWER(s.studentCode) LIKE LOWER(CONCAT('%', :search, '%'))
               OR LOWER(v.description) LIKE LOWER(CONCAT('%', :search, '%')))
        ORDER BY v.occurredAt DESC
    """)
    List<Violation> searchViolations(
        @Param("studentId") Long studentId,
        @Param("examinationId") Long examinationId,
        @Param("reviewStatus") ReviewStatus reviewStatus,
        @Param("search") String search
    );

    List<Violation> findByAttemptIdOrderByOccurredAtDesc(Long attemptId);
    List<Violation> findByAttemptIdOrderByOccurredAtAscIdAsc(Long attemptId);
    List<Violation> findByExaminationId(Long examinationId);
    List<Violation> findByAttemptIdIn(List<Long> attemptIds);
    void deleteByExaminationId(Long examinationId);
    void deleteByAttemptIdIn(List<Long> attemptIds);
    List<Violation> findByAttemptIdAndViolationTypeInOrderByOccurredAtDesc(Long attemptId, List<com.university.proctoring.entity.enums.ViolationType> types);
    List<Violation> findByExaminationIdAndStudentIdAndViolationTypeInOrderByOccurredAtDesc(Long examinationId, Long studentId, List<com.university.proctoring.entity.enums.ViolationType> types);
    long countByAttemptIdAndViolationTypeIn(Long attemptId, List<com.university.proctoring.entity.enums.ViolationType> types);
    long countByAttemptId(Long attemptId);
    long countByReviewStatus(ReviewStatus reviewStatus);
    boolean existsByStudentId(Long studentId);
    java.util.Optional<Violation> findByExternalEventId(String externalEventId);
}
