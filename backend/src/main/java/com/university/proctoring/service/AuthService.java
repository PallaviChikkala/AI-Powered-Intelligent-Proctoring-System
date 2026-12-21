package com.university.proctoring.service;

import com.university.proctoring.dto.AuthDto;
import com.university.proctoring.entity.OtpVerificationToken;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.repository.OtpVerificationTokenRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;

@Service
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final UserAccountRepository userRepo;
    private final StudentRepository studentRepo;
    private final OtpVerificationTokenRepository otpRepo;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;

    public AuthService(
        UserAccountRepository userRepo,
        StudentRepository studentRepo,
        OtpVerificationTokenRepository otpRepo,
        PasswordEncoder passwordEncoder,
        EmailService emailService
    ) {
        this.userRepo = userRepo;
        this.studentRepo = studentRepo;
        this.otpRepo = otpRepo;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
    }

    @Transactional
    public void registerStudent(AuthDto.StudentRegisterRequest req) {
        if (userRepo.existsByEmailIgnoreCase(req.email())) {
            throw new ConflictException("An account with this college email already exists.");
        }
        if (studentRepo.existsByStudentCode(req.studentCode().trim())) {
            throw new ConflictException("This college registration number is already registered.");
        }

        Student student = new Student();
        student.setStudentCode(req.studentCode().trim());
        student.setFullName(req.fullName().trim());
        student.setEmail(req.email().trim().toLowerCase());
        student.setPhone(req.phone());
        student.setDepartment(req.department().trim());
        student.setBranch(req.department().trim());
        student.setYearOfStudy(req.yearOfStudy() != null ? req.yearOfStudy() : 4);
        student.setActive(false);
        Student savedStudent = studentRepo.save(student);

        UserAccount acc = new UserAccount();
        acc.setEmail(req.email().trim().toLowerCase());
        acc.setPasswordHash(passwordEncoder.encode(req.password()));
        acc.setRole("STUDENT");
        acc.setFullName(req.fullName().trim());
        acc.setDepartment(req.department().trim());
        acc.setStudentId(savedStudent.getId());
        acc.setEmailVerified(false);
        acc.setActive(false);
        userRepo.save(acc);

        sendOtp(acc.getEmail(), "STUDENT", "EMAIL_VERIFY", acc.getFullName(), "Student Email Verification");
    }

    @Transactional
    public UserAccount authenticate(AuthDto.LoginRequest req, String expectedRole) {
        UserAccount acc = userRepo.findByEmailIgnoreCase(req.email().trim())
            .orElseThrow(() -> new BadRequestException("Invalid email or password."));

        if (!expectedRole.equals(acc.getRole())) {
            throw new BadRequestException("This account is not authorized for the " + expectedRole + " portal.");
        }
        if (!passwordEncoder.matches(req.password(), acc.getPasswordHash())) {
            throw new BadRequestException("Invalid email or password.");
        }
        if (!Boolean.TRUE.equals(acc.getEmailVerified()) || !Boolean.TRUE.equals(acc.getActive())) {
            throw new BadRequestException("Please verify your email address before signing in.");
        }
        return acc;
    }

    @Transactional
    public void verifyEmailOtp(String email, String role, String otp) {
        OtpVerificationToken token = verifyOtpInternal(email, role, "EMAIL_VERIFY", otp);
        token.setUsed(true);
        otpRepo.save(token);

        UserAccount acc = userRepo.findByEmailIgnoreCase(email.trim())
            .orElseThrow(() -> new BadRequestException("Account not found."));
        acc.setEmailVerified(true);
        acc.setActive(true);
        userRepo.save(acc);

        if ("STUDENT".equals(role) && acc.getStudentId() != null) {
            studentRepo.findById(acc.getStudentId()).ifPresent(s -> {
                s.setActive(true);
                studentRepo.save(s);
                emailService.sendRegistrationConfirmation(acc.getEmail(), acc.getFullName(), s.getStudentCode());
            });
        }
    }

    @Transactional
    public void forgotPassword(String email, String role) {
        userRepo.findByEmailIgnoreCase(email.trim())
            .filter(acc -> role.equals(acc.getRole()))
            .ifPresent(acc ->
                sendOtp(acc.getEmail(), role, "PASSWORD_RESET", acc.getFullName(), "Password Reset")
            );
    }

    @Transactional
    public void resetPassword(String email, String role, String otp, String newPassword) {
        OtpVerificationToken token = verifyOtpInternal(email, role, "PASSWORD_RESET", otp);
        token.setUsed(true);
        otpRepo.save(token);

        UserAccount acc = userRepo.findByEmailIgnoreCase(email.trim())
            .orElseThrow(() -> new BadRequestException("Invalid reset request."));
        acc.setPasswordHash(passwordEncoder.encode(newPassword));
        acc.setEmailVerified(true);
        acc.setActive(true);
        userRepo.save(acc);
        emailService.sendPasswordChangedEmail(acc.getEmail(), acc.getFullName());
    }

    @Transactional
    public void resendOtp(String email, String role, String purpose) {
        UserAccount acc = userRepo.findByEmailIgnoreCase(email.trim())
            .orElseThrow(() -> new BadRequestException("Account not found."));
        sendOtp(acc.getEmail(), role, purpose, acc.getFullName(), "Verification");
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
        acc.setEmployeeId(req.employeeId().trim());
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
