package com.university.proctoring.security;

public record AuthenticatedUser(
    Long userId,
    String email,
    String role,
    String authority,
    Long studentId,
    Long adminId,
    String fullName
) {}
