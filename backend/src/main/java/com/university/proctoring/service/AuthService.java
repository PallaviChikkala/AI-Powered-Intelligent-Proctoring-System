package com.university.proctoring.service;

import com.university.proctoring.dto.AuthDto;
import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.OtpVerificationToken;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.exception.ForbiddenException;
import com.university.proctoring.repository.MasterSheetBatchRepository;
import com.university.proctoring.repository.MasterSheetRecordRepository;
import com.university.proctoring.repository.OtpVerificationTokenRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private final UserAccountRepository userRepo;
    private final StudentRepository studentRepo;
    private final MasterSheetBatchRepository masterSheetBatchRepo;
    private final MasterSheetRecordRepository masterSheetRecordRepo;
    private final MasterSheetAuthorizationService masterSheetAuthService;
    private final OtpVerificationTokenRepository otpRepo;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;

    public AuthService(
        UserAccountRepository userRepo,
        StudentRepository studentRepo,
        MasterSheetBatchRepository masterSheetBatchRepo,
        MasterSheetRecordRepository masterSheetRecordRepo,
        MasterSheetAuthorizationService masterSheetAuthService,
        OtpVerificationTokenRepository otpRepo,
        PasswordEncoder passwordEncoder,
        EmailService emailService
    ) {
        this.userRepo = userRepo;
        this.studentRepo = studentRepo;
        this.masterSheetBatchRepo = masterSheetBatchRepo;
        this.masterSheetRecordRepo = masterSheetRecordRepo;
        this.masterSheetAuthService = masterSheetAuthService;
        this.otpRepo = otpRepo;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
    }

    @Transactional
    public void registerStudent(AuthDto.StudentRegisterRequest req) {
        throw new ForbiddenException(
            "Student self-registration is disabled. Student accounts are automatically provisioned only from the active Master Sheet uploaded by the Placement Office."
        );
    }

    private String resolveStudentCollegeEmail(UserAccount acc, String operation) {
        if (acc == null || acc.getStudentId() == null) {
            throw new ForbiddenException("Access denied. Linked student record not found.");
        }
        Student student = studentRepo.findById(acc.getStudentId())
                .orElseThrow(() -> new ForbiddenException("Access denied. Linked student record not found."));
        MasterSheetRecord rec = masterSheetAuthService.findActiveMasterSheetRecordByRollNumber(student)
                .orElseThrow(() -> new ForbiddenException(
                        "Access denied. Only students in the currently active Master Sheet may " + operation + "."));
        String collegeEmail = MasterSheetAuthorizationService.resolveAuthoritativeCollegeEmail(rec);
        if (collegeEmail.isEmpty()) {
            throw new ForbiddenException(
                    "College Email is missing or invalid in the active Master Sheet for roll number "
                            + student.getStudentCode() + ". Personal Email cannot be substituted.");
        }
        return collegeEmail;
    }

    private void rejectIfPersonalEmail(String rawEmail, String actionLabel) {
        if (masterSheetAuthService.isPersonalEmailOnly(rawEmail)) {
            throw new ForbiddenException(
                    "Personal Email cannot be used for " + actionLabel
                            + ". Please use your registered College Email.");
        }
    }

    @Transactional
    public UserAccount authenticate(AuthDto.LoginRequest req, String expectedRole) {
        String normalizedEmail = req.email().trim().toLowerCase(java.util.Locale.ROOT);
        if ("STUDENT".equals(expectedRole)) {
            rejectIfPersonalEmail(normalizedEmail, "student login");
        }
        UserAccount acc = userRepo.findByEmailIgnoreCase(normalizedEmail)
            .orElseThrow(() -> new BadRequestException("Invalid email or password."));

        if (!expectedRole.equals(acc.getRole())) {
            throw new BadRequestException("This account is not authorized for the " + expectedRole + " portal.");
        }
        if ("STUDENT".equals(expectedRole)) {
            if (!masterSheetAuthService.isStudentAccountAuthorized(acc)) {
                throw new ForbiddenException(
                    "Access denied. Only students whose registered College Email and roll number exist in the currently active Master Sheet may sign in. Please contact the Placement Office."
                );
            }
        }
        if (!passwordEncoder.matches(req.password(), acc.getPasswordHash())) {
            throw new BadRequestException("Invalid email or password.");
        }
        if (!Boolean.TRUE.equals(acc.getEmailVerified()) || !Boolean.TRUE.equals(acc.getActive())) {
            throw new BadRequestException("Please verify your College Email address before signing in.");
        }
        if ("STUDENT".equals(expectedRole) && Boolean.TRUE.equals(acc.getPasswordSetupRequired())) {
            throw new BadRequestException("Account provisioned from master sheet. Please complete first-time password setup using Activate Account.");
        }
        return acc;
    }

    @Transactional
    public void changeStudentPassword(String email, AuthDto.ChangePasswordRequest req) {
        UserAccount acc = userRepo.findByEmailIgnoreCase(email.trim())
            .orElseThrow(() -> new BadRequestException("Student account not found."));
        if (!"STUDENT".equals(acc.getRole())) {
            throw new ForbiddenException("Only student accounts can use this endpoint.");
        }
        if (!masterSheetAuthService.isStudentAccountAuthorized(acc)) {
            throw new ForbiddenException("Access denied. Only students in the currently active Master Sheet may change their password.");
        }
        if (!passwordEncoder.matches(req.currentPassword(), acc.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect.");
        }
        if (req.currentPassword().equals(req.newPassword())) {
            throw new BadRequestException("New password must be different from your temporary initial password.");
        }
        String collegeEmail = resolveStudentCollegeEmail(acc, "change their password");
        acc.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        acc.setMustChangePassword(false);
        acc.setPasswordSetupRequired(false);
        userRepo.save(acc);
        emailService.sendPasswordChangedEmail(collegeEmail, acc.getFullName());
    }

    @Transactional
    public void activateMasterSheetStudentAccount(AuthDto.ActivateStudentAccountRequest req) {
        String normalizedEmail = req.email().trim().toLowerCase();
        String normalizedCode = req.studentCode().trim();
        rejectIfPersonalEmail(normalizedEmail, "student account activation");

        UserAccount acc = userRepo.findByEmailIgnoreCase(normalizedEmail)
            .orElseThrow(() -> new BadRequestException("No provisioned student account found for this College Email address."));
        if (!"STUDENT".equals(acc.getRole()) || acc.getStudentId() == null) {
            throw new ForbiddenException("This account is not eligible for student activation.");
        }
        Student student = studentRepo.findById(acc.getStudentId())
            .orElseThrow(() -> new BadRequestException("Linked student record not found."));
        if (!Boolean.TRUE.equals(student.getActive()) || !masterSheetAuthService.isStudentEntityAuthorized(student)) {
            throw new ForbiddenException("Access denied. Your student record is not in the currently active Master Sheet.");
        }
        if (!student.getStudentCode().trim().equalsIgnoreCase(normalizedCode)) {
            throw new ForbiddenException("Roll number / registration number does not match this student email.");
        }
        if (!Boolean.TRUE.equals(acc.getPasswordSetupRequired())) {
            throw new ConflictException("This account has already been activated. Please sign in or use Forgot Password.");
        }

        acc.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        acc.setPasswordSetupRequired(false);
        acc.setEmailVerified(true);
        acc.setActive(true);
        userRepo.save(acc);
        String collegeEmail = resolveStudentCollegeEmail(acc, "activate their account");
        emailService.sendRegistrationConfirmation(collegeEmail, acc.getFullName(), student.getStudentCode());
    }

    @Transactional
    public void verifyEmailOtp(String email, String role, String otp) {
        if ("STUDENT".equals(role)) {
            rejectIfPersonalEmail(email, "student OTP verification");
        }
        OtpVerificationToken token = verifyOtpInternal(email, role, "EMAIL_VERIFY", otp);
        token.setUsed(true);
        otpRepo.save(token);

        UserAccount acc = userRepo.findByEmailIgnoreCase(email.trim())
            .orElseThrow(() -> new BadRequestException("Account not found."));
        if ("STUDENT".equals(role)) {
            boolean authorized = acc.getStudentId() != null
                    && studentRepo.findById(acc.getStudentId())
                            .map(masterSheetAuthService::isStudentEntityAuthorized)
                            .orElse(false);
            if (!authorized) {
                throw new ForbiddenException("Access denied. Only students in the currently active Master Sheet may verify and access NEXA.");
            }
        }
        acc.setEmailVerified(true);
        acc.setActive(true);
        userRepo.save(acc);

        if ("STUDENT".equals(role) && acc.getStudentId() != null) {
            studentRepo.findById(acc.getStudentId()).ifPresent(s -> {
                if (!masterSheetAuthService.isStudentEntityAuthorized(s)) {
                    throw new ForbiddenException("Access denied. Only students in the currently active Master Sheet may verify and access NEXA.");
                }
                s.setActive(true);
                studentRepo.save(s);
                String collegeEmail = resolveStudentCollegeEmail(acc, "verify their account");
                emailService.sendRegistrationConfirmation(collegeEmail, acc.getFullName(), s.getStudentCode());
            });
        }
    }

    @Transactional
    public void forgotPassword(String email, String role) {
        long t0 = System.currentTimeMillis();
        if ("STUDENT".equals(role)) {
            rejectIfPersonalEmail(email, "student password reset");
        }
        if (!emailService.isSmtpConfigured() && emailService.isSmtpRequired()) {
            log.warn("Forgot-password OTP requested for role={} but SMTP is not configured.", role);
            throw new IllegalStateException("Password reset email service is temporarily unavailable. Please contact Placement Administration.");
        }
        userRepo.findByEmailIgnoreCase(email.trim())
            .filter(acc -> role.equals(acc.getRole()))
            .filter(acc -> !"STUDENT".equals(role) || masterSheetAuthService.isStudentAccountAuthorized(acc))
            .ifPresent(acc -> {
                String recipientEmail = "STUDENT".equals(role)
                        ? resolveStudentCollegeEmail(acc, "reset their password")
                        : acc.getEmail();
                String otp = generateAndSaveOtp(recipientEmail, role, "PASSWORD_RESET");
                long otpMs = System.currentTimeMillis() - t0;
                log.info("Password reset OTP generated and persisted for role={} in {} ms; queuing async SMTP delivery.", role, otpMs);
                dispatchOtpEmailAfterCommit(recipientEmail, acc.getFullName(), otp, "Password Reset");
            });
    }

    private void dispatchOtpEmailAfterCommit(String email, String fullName, String otp, String label) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    emailService.sendOtpEmailAsync(email, fullName, otp, label);
                }
            });
        } else {
            emailService.sendOtpEmailAsync(email, fullName, otp, label);
        }
    }

    @Transactional
    public AuthDto.VerifyResetOtpResponse verifyPasswordResetOtp(String email, String role, String otp) {
        if ("STUDENT".equals(role)) {
            rejectIfPersonalEmail(email, "student OTP verification");
        }
        OtpVerificationToken token = verifyOtpInternal(email, role, "PASSWORD_RESET", otp);
        if ("STUDENT".equals(role)) {
            UserAccount acc = userRepo.findByEmailIgnoreCase(email.trim()).orElse(null);
            if (acc == null || !masterSheetAuthService.isStudentAccountAuthorized(acc)) {
                throw new ForbiddenException("Access denied. Only students in the currently active Master Sheet may reset their password.");
            }
        }
        byte[] randomBytes = new byte[32];
        RANDOM.nextBytes(randomBytes);
        String rawResetToken = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        token.setVerified(true);
        token.setResetTokenHash(sha256Hex(rawResetToken));
        token.setResetTokenExpiresAt(LocalDateTime.now().plusMinutes(10));
        otpRepo.save(token);
        return new AuthDto.VerifyResetOtpResponse(rawResetToken, 600L);
    }

    @Transactional
    public void resetPassword(String email, String role, String otp, String newPassword) {
        resetPassword(email, role, otp, null, newPassword);
    }

    @Transactional
    public void resetPassword(String email, String role, String otp, String resetToken, String newPassword) {
        if ("STUDENT".equals(role)) {
            rejectIfPersonalEmail(email, "student password reset");
        }
        OtpVerificationToken token;
        if (resetToken != null && !resetToken.isBlank()) {
            String tokenHash = sha256Hex(resetToken.trim());
            token = otpRepo.findByResetTokenHashAndEmailIgnoreCaseAndRoleAndPurposeAndUsedFalse(
                    tokenHash, email.trim(), role, "PASSWORD_RESET"
                )
                .orElseThrow(() -> new BadRequestException("Invalid or expired password reset session. Please verify your OTP again."));
            if (!Boolean.TRUE.equals(token.getVerified())
                    || token.getResetTokenExpiresAt() == null
                    || LocalDateTime.now().isAfter(token.getResetTokenExpiresAt())) {
                throw new BadRequestException("Password reset session has expired. Please request a new OTP.");
            }
        } else if (otp != null && !otp.isBlank()) {
            token = verifyOtpInternal(email, role, "PASSWORD_RESET", otp);
        } else {
            throw new BadRequestException("OTP verification is required before resetting your password.");
        }

        token.setUsed(true);
        token.setResetTokenHash(null);
        token.setResetTokenExpiresAt(null);
        otpRepo.save(token);

        UserAccount acc = userRepo.findByEmailIgnoreCase(email.trim())
            .orElseThrow(() -> new BadRequestException("Invalid reset request."));
        if ("STUDENT".equals(role) && !masterSheetAuthService.isStudentAccountAuthorized(acc)) {
            throw new ForbiddenException("Access denied. Only students in the currently active Master Sheet may reset their password.");
        }
        acc.setPasswordHash(passwordEncoder.encode(newPassword));
        if (!"STUDENT".equals(role)) {
            acc.setEmailVerified(true);
            acc.setActive(true);
        }
        acc.setMustChangePassword(false);
        acc.setPasswordSetupRequired(false);
        userRepo.save(acc);
        String confirmEmail = "STUDENT".equals(role)
                ? resolveStudentCollegeEmail(acc, "reset their password")
                : acc.getEmail();
        dispatchPasswordChangedAfterCommit(confirmEmail, acc.getFullName());
    }

    private void dispatchPasswordChangedAfterCommit(String email, String fullName) {
        Runnable sendTask = () -> {
            try {
                if (emailService.isSmtpConfigured()) {
                    emailService.sendPasswordChangedEmail(email, fullName);
                }
            } catch (Exception ex) {
                log.warn("Failed to send password changed confirmation email to {}: {}", email, ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendTask.run();
                }
            });
        } else {
            sendTask.run();
        }
    }

    private static String sha256Hex(String value) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 hashing unavailable", ex);
        }
    }

    @Transactional
    public void resendOtp(String email, String role, String purpose) {
        if ("STUDENT".equals(role)) {
            rejectIfPersonalEmail(email, "student OTP verification");
        }
        UserAccount acc = userRepo.findByEmailIgnoreCase(email.trim())
            .orElseThrow(() -> new BadRequestException("Account not found."));
        String targetEmail = acc.getEmail();
        if ("STUDENT".equals(role)) {
            boolean authorized = acc.getStudentId() != null
                    && studentRepo.findById(acc.getStudentId())
                            .map(masterSheetAuthService::isStudentEntityAuthorized)
                            .orElse(false);
            if (!authorized) {
                throw new ForbiddenException("Access denied. Only students in the currently active Master Sheet may request OTP verification.");
            }
            targetEmail = resolveStudentCollegeEmail(acc, "request OTP verification");
        }
        sendOtp(targetEmail, role, purpose, acc.getFullName(), "Verification");
    }

    @Transactional
    public void inviteOfficer(AuthDto.OfficerInviteRequest req) {
        if (userRepo.existsByEmailIgnoreCase(req.email())) {
            throw new ConflictException("An officer account with this email already exists.");
        }
        UserAccount acc = new UserAccount();
        acc.setEmail(req.email().trim().toLowerCase());
        acc.setPasswordHash(passwordEncoder.encode(String.valueOf(RANDOM.nextInt(99999999))));
        acc.setRole("OFFICER");
        acc.setFullName(req.fullName().trim());
        acc.setDepartment(req.department().trim());
        acc.setEmailVerified(false);
        acc.setActive(false);
        userRepo.save(acc);

        String otp = generateAndSaveOtp(acc.getEmail(), "OFFICER", "PASSWORD_RESET");
        emailService.sendOfficerInvitation(acc.getEmail(), acc.getFullName(), otp);
    }

    private void sendOtp(String email, String role, String purpose, String name, String label) {
        String otp = generateAndSaveOtp(email, role, purpose);
        emailService.sendOtpEmail(email, name, otp, label);
    }

    private String generateAndSaveOtp(String email, String role, String purpose) {
        otpRepo.findTopByEmailIgnoreCaseAndRoleAndPurposeAndUsedFalseOrderByLastSentAtDesc(email, role, purpose)
            .ifPresent(prev -> {
                long secs = Duration.between(prev.getLastSentAt(), LocalDateTime.now()).getSeconds();
                if (secs < 60) {
                    throw new BadRequestException("Please wait " + (60 - secs) + " seconds before requesting another OTP.");
                }
                prev.setUsed(true);
                otpRepo.save(prev);
            });

        String otp = String.format("%06d", RANDOM.nextInt(1_000_000));
        OtpVerificationToken token = new OtpVerificationToken();
        token.setEmail(email.toLowerCase());
        token.setRole(role);
        token.setPurpose(purpose);
        token.setOtpHash(passwordEncoder.encode(otp));
        token.setExpiresAt(LocalDateTime.now().plusMinutes(5));
        token.setLastSentAt(LocalDateTime.now());
        token.setAttempts(0);
        token.setUsed(false);
        otpRepo.save(token);
        return otp;
    }

    private OtpVerificationToken verifyOtpInternal(String email, String role, String purpose, String otp) {
        OtpVerificationToken token = otpRepo
            .findTopByEmailIgnoreCaseAndRoleAndPurposeAndUsedFalseOrderByLastSentAtDesc(email.trim(), role, purpose)
            .orElseThrow(() -> new BadRequestException("Invalid or expired OTP."));

        if (LocalDateTime.now().isAfter(token.getExpiresAt())) {
            throw new BadRequestException("OTP has expired. Please request a new code.");
        }
        if (token.getAttempts() >= 5) {
            throw new BadRequestException("Too many failed attempts. Please request a new OTP.");
        }
        if (!passwordEncoder.matches(otp.trim(), token.getOtpHash())) {
            token.setAttempts(token.getAttempts() + 1);
            otpRepo.save(token);
            throw new BadRequestException("Incorrect OTP. Please try again.");
        }
        return token;
    }
}
