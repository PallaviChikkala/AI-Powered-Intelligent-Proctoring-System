package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.NotificationDto;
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
    public ApiResponse<List<NotificationDto.Response>> forStudent(@PathVariable Long studentId) {
        return ApiResponse.ok(notificationService.getForStudent(studentId));
    }

    @GetMapping("/admin")
    public ApiResponse<List<NotificationDto.Response>> forAdmin() {
        return ApiResponse.ok(notificationService.getForAdmin());
    }

    @PatchMapping("/{id}/read")
    public ApiResponse<NotificationDto.Response> markRead(@PathVariable Long id) {
        return ApiResponse.ok(notificationService.markAsRead(id));
    }
}
