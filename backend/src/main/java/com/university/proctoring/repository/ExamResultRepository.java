package com.university.proctoring.repository;

import com.university.proctoring.entity.ExamResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface ExamResultRepository extends JpaRepository<ExamResult, Long> {
    Optional<ExamResult> findByAttemptId(Long attemptId);

    @Query("SELECT r FROM ExamResult r JOIN FETCH r.examination JOIN FETCH r.student JOIN FETCH r.attempt WHERE r.id = :id")
    Optional<ExamResult> findByIdWithDetails(@Param("id") Long id);

    @Query("SELECT r FROM ExamResult r JOIN FETCH r.examination JOIN FETCH r.student WHERE r.student.id = :studentId ORDER BY r.evaluatedAt DESC")
    List<ExamResult> findByStudentIdWithDetails(@Param("studentId") Long studentId);

    @Query("SELECT r FROM ExamResult r JOIN FETCH r.examination JOIN FETCH r.student JOIN FETCH r.attempt WHERE (:examId IS NULL OR r.examination.id = :examId) ORDER BY r.evaluatedAt DESC")
    List<ExamResult> findAllWithDetails(@Param("examId") Long examId);

    boolean existsByStudentId(Long studentId);
    void deleteByExaminationId(Long examinationId);
    void deleteByAttemptIdIn(List<Long> attemptIds);
}
