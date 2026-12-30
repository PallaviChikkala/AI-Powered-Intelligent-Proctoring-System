package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.FaceIdentityService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/face-verification")
public class FaceIdentityController {

    private final FaceIdentityService faceIdentityService;

    public FaceIdentityController(FaceIdentityService faceIdentityService) {
        this.faceIdentityService = faceIdentityService;
    }

    @PostMapping(value = "/verify", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> verifyLiveFace(
            @RequestParam("examinationId") Long examinationId,
            @RequestParam("file") MultipartFile file
    ) {
        Map<String, Object> result = faceIdentityService.verifyLiveFace(examinationId, file);
        return ApiResponse.ok(String.valueOf(result.getOrDefault("message", "Verification processed")), result);
    }

    @PostMapping(value = "/check-quality", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<Map<String, Object>> checkFrameQuality(
            @RequestParam("file") MultipartFile file
    ) {
        try {
            return ApiResponse.ok(faceIdentityService.checkLiveFrameQuality(file.getBytes(), file.getOriginalFilename()));
        } catch (Exception ex) {
            return ApiResponse.ok(Map.of("ready", false, "status", "UNREADABLE", "message", "Unable to read camera frame."));
        }
    }

    @GetMapping("/pending-reviews")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<Map<String, Object>>> pendingReviews() {
        return ApiResponse.ok(faceIdentityService.listPendingReviews());
    }

    @GetMapping("/logs")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<Map<String, Object>>> logs(
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) Long studentId
    ) {
        return ApiResponse.ok(faceIdentityService.searchAuditLogs(examinationId, studentId));
    }

    @PostMapping("/{stateId}/review")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> officerReview(
            @PathVariable Long stateId,
            @RequestBody Map<String, Object> body
    ) {
        boolean approve = body != null && Boolean.TRUE.equals(body.get("approve"));
        String reason = body != null && body.get("reason") != null ? String.valueOf(body.get("reason")) : "";
        return ApiResponse.ok(
                approve ? "Identity verification approved" : "Identity verification rejected",
                faceIdentityService.officerReview(stateId, approve, reason)
        );
    }
}
