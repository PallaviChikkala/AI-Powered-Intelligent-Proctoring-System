package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.MonitoringDto;
import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.ViolationService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/monitoring")
@RequiredRole({"ROLE_PLACEMENT_OFFICER"})
public class MonitoringController {

    private final ExamAttemptRepository examAttemptRepository;
    private final ViolationService violationService;

    public MonitoringController(ExamAttemptRepository examAttemptRepository, ViolationService violationService) {
        this.examAttemptRepository = examAttemptRepository;
        this.violationService = violationService;
    }

    @GetMapping("/live")
    public ApiResponse<List<MonitoringDto.LiveSessionView>> listLiveSessions() {
        List<MonitoringDto.LiveSessionView> sessions = examAttemptRepository.findActiveAttemptsWithDetails()
                .stream()
                .map(violationService::toLiveSessionView)
                .toList();
        return ApiResponse.ok(sessions);
    }

    @GetMapping("/sessions/{attemptId}")
    public ApiResponse<MonitoringDto.LiveSessionDetailView> getSessionDetail(@PathVariable Long attemptId) {
        ExamAttempt attempt = examAttemptRepository.findById(attemptId)
                .orElseThrow(() -> new ResourceNotFoundException("Attempt not found: " + attemptId));
        MonitoringDto.LiveSessionDetailView detail = new MonitoringDto.LiveSessionDetailView();
        detail.setSession(violationService.toLiveSessionView(attempt));
        detail.setViolations(violationService.search(
                attempt.getStudent().getId(), attempt.getExamination().getId(), null, null));
        return ApiResponse.ok(detail);
    }
}
