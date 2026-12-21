package com.university.proctoring.repository;

import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface QuestionRepository extends JpaRepository<Question, Long> {

    @Query("""
        SELECT DISTINCT q FROM Question q LEFT JOIN FETCH q.options
        WHERE (:subject IS NULL OR LOWER(q.subject) = LOWER(:subject))
          AND (:topic IS NULL OR LOWER(q.topic) LIKE LOWER(CONCAT('%', :topic, '%')))
          AND (:difficulty IS NULL OR q.difficulty = :difficulty)
          AND (:sourceType IS NULL OR q.sourceType = :sourceType)
          AND (:approvalStatus IS NULL OR q.approvalStatus = :approvalStatus)
        ORDER BY q.createdAt DESC
    """)
    List<Question> findFiltered(
        @Param("subject") String subject,
        @Param("topic") String topic,
        @Param("difficulty") DifficultyLevel difficulty,
        @Param("sourceType") QuestionSourceType sourceType,
        @Param("approvalStatus") ApprovalStatus approvalStatus
    );

    List<Question> findByAiJobIdOrderByIdAsc(Long aiJobId);
}
