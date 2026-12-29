package com.university.proctoring.repository;

import com.university.proctoring.entity.OtpVerificationToken;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface OtpVerificationTokenRepository extends JpaRepository<OtpVerificationToken, Long> {
    Optional<OtpVerificationToken> findTopByEmailIgnoreCaseAndRoleAndPurposeAndUsedFalseOrderByLastSentAtDesc(
        String email, String role, String purpose
    );

    Optional<OtpVerificationToken> findByResetTokenHashAndEmailIgnoreCaseAndRoleAndPurposeAndUsedFalse(
        String resetTokenHash, String email, String role, String purpose
    );
}
