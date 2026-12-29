package com.university.proctoring.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class AuthDto {

    public record StudentRegisterRequest(
        @NotBlank String fullName,
        @NotBlank String studentCode,
        @NotBlank @Email String email,
        String phone,
        @NotBlank String department,
        Integer yearOfStudy,
        @NotBlank @Size(min = 6) String password
    ) {}

    public record LoginRequest(
        @NotBlank @Email String email,
        @NotBlank String password,
        Boolean rememberMe
    ) {}

    public record VerifyOtpRequest(
        @NotBlank @Email String email,
        @NotBlank String otp
    ) {}

    public record ResendOtpRequest(
        @NotBlank @Email String email,
        @NotBlank String role,
        @NotBlank String purpose
    ) {}

    public record ForgotPasswordRequest(
        @NotBlank @Email String email
    ) {}

    public record VerifyResetOtpRequest(
        @NotBlank @Email String email,
        @NotBlank String otp
    ) {}

    public record VerifyResetOtpResponse(
        String resetToken,
        long expiresInSeconds
    ) {}

    public record ResetPasswordRequest(
        @NotBlank @Email String email,
        String otp,
        String resetToken,
        @NotBlank @Size(min = 6) String newPassword
    ) {}

    public record ActivateStudentAccountRequest(
        @NotBlank @Email String email,
        @NotBlank String studentCode,
        @NotBlank @Size(min = 6) String newPassword
    ) {}

    public record ChangePasswordRequest(
        @NotBlank String currentPassword,
        @NotBlank @Size(min = 6) String newPassword
    ) {}

    public record OfficerInviteRequest(
        @NotBlank String fullName,
        @NotBlank @Email String email,
        @NotBlank String department
    ) {}

    public record UserProfileResponse(
        Long id,
        String email,
        String role,
        String fullName,
        String department,
        Long studentId,
        Long adminId,
        Boolean emailVerified,
        Boolean active,
        String accessToken,
        Boolean mustChangePassword
    ) {}
}
