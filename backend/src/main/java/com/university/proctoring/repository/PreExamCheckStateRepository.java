package com.university.proctoring.repository;

import com.university.proctoring.entity.PreExamCheckState;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface PreExamCheckStateRepository extends JpaRepository<PreExamCheckState, Long> {
    Optional<PreExamCheckState> findByStudentIdAndExaminationId(Long studentId, Long examinationId);
    void deleteByExaminationId(Long examinationId);
}
