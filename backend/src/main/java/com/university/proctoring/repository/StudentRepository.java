package com.university.proctoring.repository;

import com.university.proctoring.entity.Student;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface StudentRepository extends JpaRepository<Student, Long> {
    Optional<Student> findByStudentCode(String studentCode);
    Optional<Student> findByEmail(String email);
    boolean existsByStudentCode(String studentCode);
    boolean existsByEmail(String email);

    @Query("""
        SELECT s FROM Student s
        WHERE (:search IS NULL OR LOWER(s.fullName) LIKE LOWER(CONCAT('%', :search, '%'))
               OR LOWER(s.studentCode) LIKE LOWER(CONCAT('%', :search, '%'))
               OR LOWER(s.email) LIKE LOWER(CONCAT('%', :search, '%')))
          AND (:department IS NULL OR s.department = :department)
          AND (:yearOfStudy IS NULL OR s.yearOfStudy = :yearOfStudy)
          AND (:active IS NULL OR s.active = :active)
        ORDER BY s.createdAt DESC
    """)
    List<Student> searchStudents(
        @Param("search") String search,
        @Param("department") String department,
        @Param("yearOfStudy") Integer yearOfStudy,
        @Param("active") Boolean active
    );

    long countByActiveTrue();
}
