package com.university.proctoring.repository;

import com.university.proctoring.entity.QuestionSet;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface QuestionSetRepository extends JpaRepository<QuestionSet, Long> {
    List<QuestionSet> findAllByOrderByUpdatedAtDesc();
    List<QuestionSet> findByStatusOrderByUpdatedAtDesc(String status);
}
