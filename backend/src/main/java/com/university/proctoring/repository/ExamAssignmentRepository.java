package com.university.proctoring.repository;

import com.university.proctoring.entity.ExamAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ExamAssignmentRepository extends JpaRepository<ExamAssignment, Long> {
    List<ExamAssignment> findByExaminationId(Long examinationId);
    long countByExaminationId(Long examinationId);
    List<ExamAssignment> findByStudentIdAndEligibleTrue(Long studentId);
    Optional<ExamAssignment> findByExaminationIdAndStudentId(Long examinationId, Long studentId);
    void deleteByExaminationId(Long examinationId);
}
