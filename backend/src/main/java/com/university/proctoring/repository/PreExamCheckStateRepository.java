package com.university.proctoring.repository;

import com.university.proctoring.entity.PreExamCheckState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PreExamCheckStateRepository extends JpaRepository<PreExamCheckState, Long> {
    Optional<PreExamCheckState> findByStudentIdAndExaminationId(Long studentId, Long examinationId);
    void deleteByExaminationId(Long examinationId);

    @Query("SELECT p FROM PreExamCheckState p JOIN FETCH p.student JOIN FETCH p.examination "
            + "WHERE p.faceVerificationStatus IN :statuses "
            + "ORDER BY p.updatedAt DESC")
    List<PreExamCheckState> findByFaceVerificationStatusesWithDetails(@Param("statuses") Collection<String> statuses);

    @Query("SELECT p FROM PreExamCheckState p JOIN FETCH p.student JOIN FETCH p.examination WHERE p.id = :id")
    Optional<PreExamCheckState> findByIdWithDetails(@Param("id") Long id);
}
