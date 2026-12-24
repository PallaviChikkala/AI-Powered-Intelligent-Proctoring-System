package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.NotificationDto;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.service.NotificationService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/student/{studentId}")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<NotificationDto.Response>> forStudent(@PathVariable Long studentId) {
        Long authorizedId = SecurityUtils.resolveAuthorizedStudentId(studentId);
        return ApiResponse.ok(notificationService.getForStudent(authorizedId));
    }

    @GetMapping("/admin")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<NotificationDto.Response>> forAdmin() {
        return ApiResponse.ok(notificationService.getForAdmin());
    }

    @PatchMapping("/{id}/read")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<NotificationDto.Response> markRead(@PathVariable Long id) {
        return ApiResponse.ok(notificationService.markAsRead(id));
    }
}
