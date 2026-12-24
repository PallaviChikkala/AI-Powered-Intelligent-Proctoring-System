package com.university.proctoring.dto;

import java.time.LocalDateTime;

public class AdminDto {

    public record OfficerResponse(
        int serialNumber,
        Long id,
        String fullName,
        String email,
        String designation,
        String department,
        Boolean active,
        String roleCode,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
    ) {}
}
