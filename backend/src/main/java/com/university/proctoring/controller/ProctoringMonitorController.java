package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.ProctoringSessionDto;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.service.ProctoringMonitorService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/proctoring")
public class ProctoringMonitorController {

    private static final Logger log = LoggerFactory.getLogger(ProctoringMonitorController.class);

    private final ProctoringMonitorService proctoringMonitorService;

    public ProctoringMonitorController(ProctoringMonitorService proctoringMonitorService) {
        this.proctoringMonitorService = proctoringMonitorService;
    }

    @PostMapping("/screen-share/start")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<ProctoringSessionDto.ScreenShareStatusResponse> startScreenShare(
            @Valid @RequestBody ProctoringSessionDto.ScreenShareStartRequest req
    ) {
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
        return ApiResponse.ok("Screen sharing session started",
                proctoringMonitorService.startScreenShare(studentId, req));
    }

    @PostMapping("/screen-share/{sessionToken}/heartbeat")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<ProctoringSessionDto.ScreenShareStatusResponse> heartbeat(
            @PathVariable String sessionToken,
            @RequestBody ProctoringSessionDto.ScreenShareHeartbeatRequest req
    ) {
        return ApiResponse.ok(proctoringMonitorService.heartbeat(sessionToken, req));
    }

    @PostMapping("/screen-share/{sessionToken}/interrupt")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<ProctoringSessionDto.ScreenShareStatusResponse> interrupt(
            @PathVariable String sessionToken,
            @RequestBody(required = false) ProctoringSessionDto.ScreenShareInterruptRequest req
    ) {
        return ApiResponse.ok("Screen sharing interruption recorded",
                proctoringMonitorService.recordInterruption(sessionToken, req));
    }

    @PostMapping("/screen-share/{sessionToken}/recover")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<ProctoringSessionDto.ScreenShareStatusResponse> recover(@PathVariable String sessionToken) {
        return ApiResponse.ok("Screen sharing recovered",
                proctoringMonitorService.recoverSharing(sessionToken));
    }

    @PostMapping("/screen-share/{sessionToken}/stop")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<ProctoringSessionDto.ScreenShareStatusResponse> stop(
            @PathVariable String sessionToken,
            @RequestParam(defaultValue = "false") boolean examEnded
    ) {
        return ApiResponse.ok("Screen sharing closed",
                proctoringMonitorService.stopSharing(sessionToken, examEnded));
    }

    @GetMapping("/screen-share/status")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ProctoringSessionDto.ScreenShareStatusResponse> screenShareStatus(
            @RequestParam Long examinationId,
            @RequestParam(required = false) Long studentId
    ) {
        return ApiResponse.ok(proctoringMonitorService.getStatus(examinationId, studentId));
    }

    @PostMapping("/tab-switches")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<ProctoringSessionDto.TabSwitchIncidentResponse> reportTabSwitch(
            @Valid @RequestBody ProctoringSessionDto.TabSwitchReportRequest req
    ) {
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
        return ApiResponse.ok("Tab switch incident recorded",
                proctoringMonitorService.recordTabSwitch(studentId, req));
    }

    @GetMapping("/tab-switches")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> getTabSwitchHistory(
            @RequestParam(required = false) Long attemptId,
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) Long studentId
    ) {
        return ApiResponse.ok(proctoringMonitorService.getTabSwitchHistory(attemptId, examinationId, studentId));
    }

    @GetMapping("/pre-exam/status")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> getPreExamStatus(
            @RequestParam Long examinationId,
            @RequestParam(required = false) Long studentId
    ) {
        return ApiResponse.ok(proctoringMonitorService.getPreExamStatus(examinationId, studentId));
    }

    @PostMapping("/pre-exam/otp/send")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> sendExamOtp(@RequestParam Long examinationId) {
        return ApiResponse.ok("Verification OTP sent", proctoringMonitorService.sendExamOtp(examinationId));
    }

    @PostMapping("/pre-exam/otp/verify")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> verifyExamOtp(
            @RequestParam Long examinationId,
            @RequestParam String otp
    ) {
        return ApiResponse.ok("Email OTP verified successfully", proctoringMonitorService.verifyExamOtp(examinationId, otp));
    }

    @PostMapping("/pre-exam/camera-check")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> recordCameraCheck(
            @RequestParam Long examinationId,
            @RequestParam(defaultValue = "true") boolean passed
    ) {
        return ApiResponse.ok("Camera check recorded", proctoringMonitorService.recordCameraCheck(examinationId, passed));
    }

    @PostMapping("/pre-exam/mic-check")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> recordMicCheck(
            @RequestParam Long examinationId,
            @RequestParam(defaultValue = "true") boolean passed
    ) {
        return ApiResponse.ok("Microphone check recorded", proctoringMonitorService.recordMicCheck(examinationId, passed));
    }

    @PostMapping("/pre-exam/instructions/agree")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> agreeToInstructions(@RequestParam Long examinationId) {
        return ApiResponse.ok("Examination instructions agreed", proctoringMonitorService.recordInstructionsAgreement(examinationId));
    }

    @PostMapping(value = "/ai/analyze-pose", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> analyzePose(
            @RequestParam Long attemptId,
            @RequestParam("file") MultipartFile file
    ) {
        try {
            return ApiResponse.ok(proctoringMonitorService.analyzeLivePose(
                    attemptId, file.getBytes(), file.getOriginalFilename()
            ));
        } catch (Exception ex) {
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("ok", false);
            fallback.put("aiServiceStatus", "UNAVAILABLE");
            fallback.put("headPoseDirection", "UNKNOWN");
            fallback.put("events", List.of());
            fallback.put("immediateAlerts", List.of());
            return ApiResponse.ok(fallback);
        }
    }

    @PostMapping(value = "/ai/analyze-frame", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> analyzeFrame(
            @RequestParam Long attemptId,
            @RequestParam("file") MultipartFile file
    ) {
        try {
            return ApiResponse.ok(proctoringMonitorService.analyzeLiveFrame(
                    attemptId, file.getBytes(), file.getOriginalFilename()
            ));
        } catch (Exception ex) {
            String message = ex.getMessage() != null && !ex.getMessage().isBlank()
                    ? ex.getMessage()
                    : ex.getClass().getSimpleName();
            log.error("Live AI frame analysis failed for attempt {}: {}", attemptId, message, ex);
            Map<String, Object> fallback = new LinkedHashMap<>();
            fallback.put("ok", false);
            fallback.put("aiServiceStatus", "UNAVAILABLE");
            fallback.put("detectionStatus", "UNAVAILABLE");
            fallback.put("phoneDetected", false);
            fallback.put("error", message);
            fallback.put("events", List.of());
            return ApiResponse.ok(fallback);
        }
    }
}
