package com.university.proctoring.repository;

import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.enums.ExamStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ExaminationRepository extends JpaRepository<Examination, Long> {
    Optional<Examination> findByExamCode(String examCode);
    boolean existsByExamCode(String examCode);
    List<Examination> findAllByOrderByStartTimeDesc();
    List<Examination> findByStatusOrderByStartTimeAsc(ExamStatus status);
    long countByStatus(ExamStatus status);
}
