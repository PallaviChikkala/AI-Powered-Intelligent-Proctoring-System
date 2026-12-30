package com.university.proctoring.repository;

import com.university.proctoring.entity.Student;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface StudentRepository extends JpaRepository<Student, Long> {
    Optional<Student> findByStudentCode(String studentCode);
    Optional<Student> findByStudentCodeIgnoreCase(String studentCode);
    Optional<Student> findByEmail(String email);
    Optional<Student> findByEmailIgnoreCase(String email);
    List<Student> findByPersonalEmailIgnoreCase(String personalEmail);
    Optional<Student> findByCollegeEmailIgnoreCase(String collegeEmail);
    boolean existsByStudentCode(String studentCode);
    boolean existsByStudentCodeIgnoreCase(String studentCode);
    boolean existsByEmail(String email);
    boolean existsByEmailIgnoreCase(String email);

    @Query("""
        SELECT DISTINCT s.branch FROM Student s
        WHERE s.active = true
          AND s.masterSheetBatchId = :batchId
          AND s.branch IS NOT NULL AND TRIM(s.branch) <> ''
          AND EXISTS (
              SELECT 1 FROM MasterSheetRecord r
              WHERE r.batch.id = :batchId
                AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
                AND LOWER(TRIM(r.email)) = LOWER(TRIM(s.email))
                AND UPPER(TRIM(r.studentCode)) = UPPER(TRIM(s.studentCode))
          )
        ORDER BY s.branch ASC
    """)
    List<String> findDistinctBranchesInBatch(@Param("batchId") Long batchId);

    @Query("""
        SELECT DISTINCT s.department FROM Student s
        WHERE s.active = true
          AND s.masterSheetBatchId = :batchId
          AND s.department IS NOT NULL AND TRIM(s.department) <> ''
          AND EXISTS (
              SELECT 1 FROM MasterSheetRecord r
              WHERE r.batch.id = :batchId
                AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
                AND LOWER(TRIM(r.email)) = LOWER(TRIM(s.email))
                AND UPPER(TRIM(r.studentCode)) = UPPER(TRIM(s.studentCode))
          )
        ORDER BY s.department ASC
    """)
    List<String> findDistinctDepartmentsInBatch(@Param("batchId") Long batchId);

    @Query("""
        SELECT DISTINCT s.graduationBatch FROM Student s
        WHERE s.active = true
          AND s.masterSheetBatchId = :batchId
          AND s.graduationBatch IS NOT NULL AND TRIM(s.graduationBatch) <> ''
          AND EXISTS (
              SELECT 1 FROM MasterSheetRecord r
              WHERE r.batch.id = :batchId
                AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
                AND LOWER(TRIM(r.email)) = LOWER(TRIM(s.email))
                AND UPPER(TRIM(r.studentCode)) = UPPER(TRIM(s.studentCode))
          )
        ORDER BY s.graduationBatch ASC
    """)
    List<String> findDistinctGraduationBatchesInBatch(@Param("batchId") Long batchId);

    @Query("""
        SELECT DISTINCT s.gender FROM Student s
        WHERE s.active = true
          AND s.masterSheetBatchId = :batchId
          AND s.gender IS NOT NULL AND TRIM(s.gender) <> ''
          AND LOWER(TRIM(s.gender)) <> 'unspecified'
          AND EXISTS (
              SELECT 1 FROM MasterSheetRecord r
              WHERE r.batch.id = :batchId
                AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
                AND LOWER(TRIM(r.email)) = LOWER(TRIM(s.email))
                AND UPPER(TRIM(r.studentCode)) = UPPER(TRIM(s.studentCode))
          )
        ORDER BY s.gender ASC
    """)
    List<String> findDistinctGendersInBatch(@Param("batchId") Long batchId);

    @Query("""
        SELECT s FROM Student s
        WHERE s.active = true
          AND s.masterSheetBatchId = :batchId
          AND EXISTS (
              SELECT 1 FROM MasterSheetRecord r
              WHERE r.batch.id = :batchId
                AND r.validationStatus = com.university.proctoring.entity.enums.MasterSheetValidationStatus.VALID
                AND LOWER(TRIM(r.email)) = LOWER(TRIM(s.email))
                AND UPPER(TRIM(r.studentCode)) = UPPER(TRIM(s.studentCode))
          )
          AND (:gender IS NULL OR LOWER(TRIM(s.gender)) = LOWER(TRIM(:gender)))
          AND (:pwd IS NULL OR s.pwd = :pwd)
          AND (:minCgpa IS NULL OR (s.cgpa IS NOT NULL AND s.cgpa >= :minCgpa))
          AND (:maxCgpa IS NULL OR (s.cgpa IS NOT NULL AND s.cgpa <= :maxCgpa))
          AND (:branch IS NULL OR LOWER(TRIM(s.branch)) = LOWER(TRIM(:branch)))
          AND (:department IS NULL OR LOWER(TRIM(s.department)) = LOWER(TRIM(:department)))
          AND (:maxActiveBacklogs IS NULL OR s.activeBacklogs IS NULL OR s.activeBacklogs <= :maxActiveBacklogs)
          AND (:graduationBatch IS NULL OR LOWER(TRIM(s.graduationBatch)) = LOWER(TRIM(:graduationBatch)))
        ORDER BY s.studentCode ASC
    """)
    List<Student> filterEligibleStudentsInBatch(
        @Param("batchId") Long batchId,
        @Param("gender") String gender,
        @Param("pwd") Boolean pwd,
        @Param("minCgpa") java.math.BigDecimal minCgpa,
        @Param("maxCgpa") java.math.BigDecimal maxCgpa,
        @Param("branch") String branch,
        @Param("department") String department,
        @Param("maxActiveBacklogs") Integer maxActiveBacklogs,
        @Param("graduationBatch") String graduationBatch
    );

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
