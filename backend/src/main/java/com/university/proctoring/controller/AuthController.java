package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.AuthDto;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.AuthService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final String ACCESS_COOKIE = "uniproctor_access_token";
    private static final String REFRESH_COOKIE = "uniproctor_refresh_token";

    private final AuthService authService;
    private final JwtService jwtService;
    private final UserAccountRepository userRepo;
    private final com.university.proctoring.service.MasterSheetAuthorizationService masterSheetAuthService;

    @org.springframework.beans.factory.annotation.Value("${app.auth.cookie-secure:false}")
    private boolean cookieSecure;

    @org.springframework.beans.factory.annotation.Value("${app.auth.cookie-same-site:Lax}")
    private String cookieSameSite;

    public AuthController(
        AuthService authService,
        JwtService jwtService,
        UserAccountRepository userRepo,
        com.university.proctoring.service.MasterSheetAuthorizationService masterSheetAuthService
    ) {
        this.authService = authService;
        this.jwtService = jwtService;
        this.userRepo = userRepo;
        this.masterSheetAuthService = masterSheetAuthService;
    }

    @PostMapping("/student/register")
    public ResponseEntity<ApiResponse<Void>> registerStudent(@Valid @RequestBody AuthDto.StudentRegisterRequest req) {
        authService.registerStudent(req);
        return ResponseEntity.ok(ApiResponse.ok("Registration successful. Please verify your email with the 6-digit OTP.", null));
    }

    @PostMapping("/student/activate-account")
    public ResponseEntity<ApiResponse<Void>> activateStudentAccount(
        @Valid @RequestBody AuthDto.ActivateStudentAccountRequest req
    ) {
        authService.activateMasterSheetStudentAccount(req);
        return ResponseEntity.ok(ApiResponse.ok("Account activated and password set. You can now sign in with your college email and password.", null));
    }

    @PostMapping("/student/change-password")
    @RequiredRole({"ROLE_STUDENT"})
    public ResponseEntity<ApiResponse<Void>> changeStudentPassword(
        @Valid @RequestBody AuthDto.ChangePasswordRequest req
    ) {
        String email = com.university.proctoring.security.SecurityUtils.getCurrentUser()
            .map(com.university.proctoring.security.AuthenticatedUser::email)
            .orElseThrow(() -> new com.university.proctoring.exception.ForbiddenException("Authentication required."));
        authService.changeStudentPassword(email, req);
        return ResponseEntity.ok(ApiResponse.ok("Password updated successfully.", null));
    }

    @PostMapping("/student/login")
    public ResponseEntity<ApiResponse<AuthDto.UserProfileResponse>> loginStudent(
        @Valid @RequestBody AuthDto.LoginRequest req,
        HttpServletResponse response
    ) {
        UserAccount acc = authService.authenticate(req, "STUDENT");
        String access = setAuthCookies(response, acc, Boolean.TRUE.equals(req.rememberMe()));
        return ResponseEntity.ok(ApiResponse.ok("Login successful", toProfile(acc, access)));
    }

    @PostMapping("/student/verify-email")
    public ResponseEntity<ApiResponse<Void>> verifyStudentEmail(@Valid @RequestBody AuthDto.VerifyOtpRequest req) {
        authService.verifyEmailOtp(req.email(), "STUDENT", req.otp());
        return ResponseEntity.ok(ApiResponse.ok("Email verified and student account activated.", null));
    }

    @PostMapping("/student/forgot-password")
    public ResponseEntity<ApiResponse<Void>> studentForgotPassword(@Valid @RequestBody AuthDto.ForgotPasswordRequest req) {
        authService.forgotPassword(req.email(), "STUDENT");
        return ResponseEntity.ok(ApiResponse.ok("If the email is registered, a password reset OTP is being sent.", null));
    }

    @PostMapping("/student/verify-reset-otp")
    public ResponseEntity<ApiResponse<AuthDto.VerifyResetOtpResponse>> studentVerifyResetOtp(
        @Valid @RequestBody AuthDto.VerifyResetOtpRequest req
    ) {
        AuthDto.VerifyResetOtpResponse resp = authService.verifyPasswordResetOtp(req.email(), "STUDENT", req.otp());
        return ResponseEntity.ok(ApiResponse.ok("OTP verified. You may now set a new password.", resp));
    }

    @PostMapping("/student/reset-password")
    public ResponseEntity<ApiResponse<Void>> studentResetPassword(@Valid @RequestBody AuthDto.ResetPasswordRequest req) {
        authService.resetPassword(req.email(), "STUDENT", req.otp(), req.resetToken(), req.newPassword());
        return ResponseEntity.ok(ApiResponse.ok("Password updated successfully. You can now sign in with your new password.", null));
    }

    @PostMapping("/officer/login")
    public ResponseEntity<ApiResponse<AuthDto.UserProfileResponse>> loginOfficer(
        @Valid @RequestBody AuthDto.LoginRequest req,
        HttpServletResponse response
    ) {
        UserAccount acc = authService.authenticate(req, "OFFICER");
        String access = setAuthCookies(response, acc, Boolean.TRUE.equals(req.rememberMe()));
        return ResponseEntity.ok(ApiResponse.ok("Officer login successful", toProfile(acc, access)));
    }

    @PostMapping("/officer/verify-email")
    public ResponseEntity<ApiResponse<Void>> verifyOfficerEmail(@Valid @RequestBody AuthDto.VerifyOtpRequest req) {
        authService.verifyEmailOtp(req.email(), "OFFICER", req.otp());
        return ResponseEntity.ok(ApiResponse.ok("Officer email verified.", null));
    }

    @PostMapping("/officer/forgot-password")
    public ResponseEntity<ApiResponse<Void>> officerForgotPassword(@Valid @RequestBody AuthDto.ForgotPasswordRequest req) {
        authService.forgotPassword(req.email(), "OFFICER");
        return ResponseEntity.ok(ApiResponse.ok("If the email is registered, a password reset OTP is being sent.", null));
    }

    @PostMapping("/officer/verify-reset-otp")
    public ResponseEntity<ApiResponse<AuthDto.VerifyResetOtpResponse>> officerVerifyResetOtp(
        @Valid @RequestBody AuthDto.VerifyResetOtpRequest req
    ) {
        AuthDto.VerifyResetOtpResponse resp = authService.verifyPasswordResetOtp(req.email(), "OFFICER", req.otp());
        return ResponseEntity.ok(ApiResponse.ok("OTP verified. You may now set a new password.", resp));
    }

    @PostMapping("/officer/reset-password")
    public ResponseEntity<ApiResponse<Void>> officerResetPassword(@Valid @RequestBody AuthDto.ResetPasswordRequest req) {
        authService.resetPassword(req.email(), "OFFICER", req.otp(), req.resetToken(), req.newPassword());
        return ResponseEntity.ok(ApiResponse.ok("Password updated successfully. You can now sign in with your new password.", null));
    }

    @PostMapping("/officer/invite")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<ApiResponse<Void>> inviteOfficer(@Valid @RequestBody AuthDto.OfficerInviteRequest req) {
        authService.inviteOfficer(req);
        return ResponseEntity.ok(ApiResponse.ok("Officer invitation sent via SMTP.", null));
    }

    @PostMapping("/resend-otp")
    public ResponseEntity<ApiResponse<Void>> resendOtp(@Valid @RequestBody AuthDto.ResendOtpRequest req) {
        authService.resendOtp(req.email(), req.role(), req.purpose());
        return ResponseEntity.ok(ApiResponse.ok("A new OTP has been sent.", null));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(HttpServletResponse response) {
        clearCookie(response, ACCESS_COOKIE);
        clearCookie(response, REFRESH_COOKIE);
        return ResponseEntity.ok(ApiResponse.ok("Logged out", null));
    }

    @GetMapping("/profile")
    public ResponseEntity<ApiResponse<AuthDto.UserProfileResponse>> profile(HttpServletRequest request) {
        String token = null;
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            token = header.substring(7).trim();
        }
        if (token == null || token.isBlank()) {
            token = extractCookie(request, ACCESS_COOKIE);
        }
        if (token == null || token.isBlank()) {
            return ResponseEntity.status(401).body(ApiResponse.error("Not authenticated"));
        }
        try {
            Claims claims = jwtService.parseClaims(token);
            UserAccount acc = userRepo.findByEmailIgnoreCase(claims.getSubject()).orElse(null);
            if (acc == null || !Boolean.TRUE.equals(acc.getActive()) || !Boolean.TRUE.equals(acc.getEmailVerified())) {
                return ResponseEntity.status(401).body(ApiResponse.error("Session invalid"));
            }
            if ("STUDENT".equalsIgnoreCase(acc.getRole()) && !masterSheetAuthService.isStudentAccountAuthorized(acc)) {
                return ResponseEntity.status(403).body(ApiResponse.error(
                    "Access denied. Your student record is not authorized in the currently active Master Sheet."
                ));
            }
            return ResponseEntity.ok(ApiResponse.ok(toProfile(acc, null)));
        } catch (Exception ex) {
            return ResponseEntity.status(401).body(ApiResponse.error("Session expired"));
        }
    }

    private String setAuthCookies(HttpServletResponse response, UserAccount acc, boolean rememberMe) {
        String access = jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
        String refresh = jwtService.generateRefreshToken(acc.getId(), acc.getEmail(), acc.getRole());
        int maxAge = rememberMe ? 7 * 24 * 3600 : -1;

        response.addHeader("Set-Cookie", ResponseCookie.from(ACCESS_COOKIE, access)
            .httpOnly(true).secure(cookieSecure).path("/").sameSite(cookieSameSite).maxAge(maxAge).build().toString());
        response.addHeader("Set-Cookie", ResponseCookie.from(REFRESH_COOKIE, refresh)
            .httpOnly(true).secure(cookieSecure).path("/").sameSite(cookieSameSite).maxAge(maxAge).build().toString());
        return access;
    }

    private void clearCookie(HttpServletResponse response, String name) {
        response.addHeader("Set-Cookie", ResponseCookie.from(name, "")
            .httpOnly(true).secure(cookieSecure).path("/").sameSite(cookieSameSite).maxAge(0).build().toString());
    }

    private String extractCookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return null;
        for (Cookie c : request.getCookies()) {
            if (name.equals(c.getName())) return c.getValue();
        }
        return null;
    }

    private AuthDto.UserProfileResponse toProfile(UserAccount acc, String accessToken) {
        return new AuthDto.UserProfileResponse(
            acc.getId(), acc.getEmail(), acc.getRole(), acc.getFullName(),
            acc.getDepartment(), acc.getStudentId(),
            acc.getAdminId(), acc.getEmailVerified(), acc.getActive(), accessToken,
            Boolean.TRUE.equals(acc.getMustChangePassword())
        );
    }
}
