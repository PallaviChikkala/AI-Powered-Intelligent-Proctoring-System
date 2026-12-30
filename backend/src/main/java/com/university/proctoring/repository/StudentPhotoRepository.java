package com.university.proctoring.repository;

import com.university.proctoring.entity.StudentPhoto;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StudentPhotoRepository extends JpaRepository<StudentPhoto, Long> {
    Optional<StudentPhoto> findByStudentId(Long studentId);
    Optional<StudentPhoto> findByStudentCodeIgnoreCase(String studentCode);
    boolean existsByStudentId(Long studentId);
    List<StudentPhoto> findByStudentIdIn(Collection<Long> studentIds);

    @Query("SELECT p FROM StudentPhoto p JOIN FETCH p.student ORDER BY p.studentCode ASC")
    List<StudentPhoto> findAllWithStudent();
}
