package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.ExamAttemptDto;
import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.ExamAttemptService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/exam-attempts")
public class ExamAttemptController {

    private final ExamAttemptService examAttemptService;
    private final SebController sebController;

    public ExamAttemptController(ExamAttemptService examAttemptService, SebController sebController) {
        this.examAttemptService = examAttemptService;
        this.sebController = sebController;
    }

    @PostMapping("/start")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<ExamAttemptDto.AttemptSessionResponse> start(
            @Valid @RequestBody ExamAttemptDto.StartRequest req,
            HttpServletRequest request
    ) {
        boolean sebVerified = sebController.isRequestSebVerified(request);
        return ApiResponse.ok("Examination session initialized", examAttemptService.startOrResume(req, sebVerified));
    }

    @GetMapping("/{attemptId}")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ExamAttemptDto.AttemptSessionResponse> getSession(@PathVariable Long attemptId) {
        return ApiResponse.ok(examAttemptService.getSession(attemptId));
    }

    @PutMapping("/{attemptId}/answer")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> saveAnswer(
            @PathVariable Long attemptId,
            @Valid @RequestBody ExamAttemptDto.SaveAnswerRequest req
    ) {
        return ApiResponse.ok("Answer saved", examAttemptService.saveAnswer(attemptId, req));
    }

    @PatchMapping("/{attemptId}/telemetry")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Void> updateTelemetry(
            @PathVariable Long attemptId,
            @RequestBody ExamAttemptDto.TelemetryUpdateRequest req
    ) {
        examAttemptService.updateTelemetry(attemptId, req);
        return ApiResponse.ok("Telemetry updated", null);
    }

    @PostMapping("/{attemptId}/submit")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<ResultDto.Response> submit(
            @PathVariable Long attemptId,
            @RequestParam(defaultValue = "false") boolean autoSubmit
    ) {
        return ApiResponse.ok("Examination submitted successfully", examAttemptService.submit(attemptId, autoSubmit));
    }
}
