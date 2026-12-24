package com.university.proctoring.repository;

import com.university.proctoring.entity.ExamQuestion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface ExamQuestionRepository extends JpaRepository<ExamQuestion, Long> {
    @Query("SELECT eq FROM ExamQuestion eq JOIN FETCH eq.question q LEFT JOIN FETCH q.options WHERE eq.examination.id = :examId ORDER BY eq.questionOrder ASC")
    List<ExamQuestion> findByExaminationIdWithQuestions(@Param("examId") Long examId);

    @Query("SELECT eq FROM ExamQuestion eq JOIN FETCH eq.examination e WHERE eq.question.id = :questionId")
    List<ExamQuestion> findByQuestionIdWithExamination(@Param("questionId") Long questionId);

    void deleteByExaminationId(Long examId);
    void deleteByQuestionId(Long questionId);
    long countByExaminationId(Long examinationId);
    boolean existsByExaminationIdAndQuestionId(Long examinationId, Long questionId);
}
