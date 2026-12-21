package com.university.proctoring.repository;

import com.university.proctoring.entity.ExamQuestion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface ExamQuestionRepository extends JpaRepository<ExamQuestion, Long> {
    @Query("SELECT eq FROM ExamQuestion eq JOIN FETCH eq.question q LEFT JOIN FETCH q.options WHERE eq.examination.id = :examId ORDER BY eq.questionOrder ASC")
    List<ExamQuestion> findByExaminationIdWithQuestions(@Param("examId") Long examId);

    void deleteByExaminationId(Long examId);
    long countByExaminationId(Long examId);
}
