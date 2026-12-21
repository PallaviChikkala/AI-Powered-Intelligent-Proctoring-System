package com.university.proctoring.repository;

import com.university.proctoring.entity.IdVerification;
import com.university.proctoring.entity.enums.VerificationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface IdVerificationRepository extends JpaRepository<IdVerification, Long> {
    List<IdVerification> findByStudentIdOrderBySubmittedAtDesc(Long studentId);
    Optional<IdVerification> findTopByStudentIdOrderBySubmittedAtDesc(Long studentId);
    List<IdVerification> findAllByOrderBySubmittedAtDesc();
    List<IdVerification> findByStatusOrderBySubmittedAtDesc(VerificationStatus status);
}
