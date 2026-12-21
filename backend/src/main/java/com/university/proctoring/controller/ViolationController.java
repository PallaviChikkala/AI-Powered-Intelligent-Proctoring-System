package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.ViolationDto;
import com.university.proctoring.entity.enums.ReviewStatus;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.ViolationService;
import com.university.proctoring.util.StorageService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/violations")
public class ViolationController {

    private final ViolationService violationService;
    private final StorageService storageService;

    public ViolationController(ViolationService violationService, StorageService storageService) {
        this.violationService = violationService;
        this.storageService = storageService;
    }

    @GetMapping
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<ViolationDto.Response>> list(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) ReviewStatus reviewStatus,
            @RequestParam(required = false) String search
    ) {
        return ApiResponse.ok(violationService.search(studentId, examinationId, reviewStatus, search));
    }

    @PostMapping
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ViolationDto.Response> report(@Valid @RequestBody ViolationDto.ReportRequest req) {
        return ApiResponse.ok("Incident alert recorded", violationService.recordIncident(req));
    }

    @PostMapping(value = "/evidence", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, String>> uploadEvidence(@RequestParam("file") MultipartFile file) {
        StorageService.StoredFile stored = storageService.storeImage(file, "evidence");
        return ApiResponse.ok(Map.of("screenshotUrl", stored.url(), "storageProvider", stored.provider()));
    }

    @PatchMapping("/{id}/review")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ViolationDto.Response> review(
            @PathVariable Long id,
            @Valid @RequestBody ViolationDto.ReviewRequest req
    ) {
        return ApiResponse.ok("Violation alert reviewed", violationService.reviewIncident(id, req));
    }

    @DeleteMapping("/{id}/evidence")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Void> purgeEvidence(@PathVariable Long id) {
        violationService.purgeEvidence(id);
        return ApiResponse.ok("Evidence screenshot deleted per retention policy", null);
    }
}
