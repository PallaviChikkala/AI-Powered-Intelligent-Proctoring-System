package com.university.proctoring.repository;

import com.university.proctoring.entity.UserAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {
    Optional<UserAccount> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByStudentId(Long studentId);
    Optional<UserAccount> findByStudentId(Long studentId);
    boolean existsByAdminId(Long adminId);
    Optional<UserAccount> findByAdminId(Long adminId);
}
