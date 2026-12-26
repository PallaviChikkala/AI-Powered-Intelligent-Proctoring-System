package com.university.proctoring.repository;

import com.university.proctoring.entity.IdVerification;
import com.university.proctoring.entity.enums.VerificationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

public interface IdVerificationRepository extends JpaRepository<IdVerification, Long> {
    List<IdVerification> findByStudentIdOrderBySubmittedAtDesc(Long studentId);
    Optional<IdVerification> findTopByStudentIdOrderBySubmittedAtDesc(Long studentId);
    Optional<IdVerification> findTopByStudentIdAndExaminationIdOrderBySubmittedAtDesc(Long studentId, Long examinationId);
    List<IdVerification> findAllByOrderBySubmittedAtDesc();
    List<IdVerification> findByStatusOrderBySubmittedAtDesc(VerificationStatus status);
    boolean existsByStudentId(Long studentId);
    void deleteByExaminationId(Long examinationId);

    @Query("""
        SELECT v.student.id, v.status FROM IdVerification v
        WHERE v.submittedAt = (
            SELECT MAX(v2.submittedAt) FROM IdVerification v2 WHERE v2.student.id = v.student.id
        )
    """)
    List<Object[]> findLatestStatusPerStudent();
}
