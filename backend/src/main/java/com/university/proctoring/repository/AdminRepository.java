package com.university.proctoring.repository;

import com.university.proctoring.entity.Admin;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface AdminRepository extends JpaRepository<Admin, Long> {
    Optional<Admin> findByEmployeeCode(String employeeCode);
    Optional<Admin> findByEmail(String email);
    List<Admin> findAllByOrderByIdAsc();
}
