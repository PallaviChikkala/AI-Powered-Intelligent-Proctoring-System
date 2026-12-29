package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.ViolationDto;
import com.university.proctoring.entity.Violation;
import com.university.proctoring.entity.enums.ReviewStatus;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.ViolationRepository;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.service.ViolationService;
import com.university.proctoring.util.StorageService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/violations")
public class ViolationController {

    private final ViolationService violationService;
    private final StorageService storageService;
    private final ViolationRepository violationRepository;

    public ViolationController(
            ViolationService violationService,
            StorageService storageService,
            ViolationRepository violationRepository
    ) {
        this.violationService = violationService;
        this.storageService = storageService;
        this.violationRepository = violationRepository;
    }

    @GetMapping
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<ViolationDto.Response>> list(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) ReviewStatus reviewStatus,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean hasEvidence,
            @RequestParam(required = false) Boolean archived
    ) {
        return ApiResponse.ok(violationService.search(studentId, examinationId, reviewStatus, search, hasEvidence, archived));
    }

    @PostMapping
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ViolationDto.Response> report(@Valid @RequestBody ViolationDto.ReportRequest req) {
        req.setStudentId(SecurityUtils.resolveAuthorizedStudentId(req.getStudentId()));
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

    @PostMapping("/{id}/archive")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ViolationDto.Response> archiveIncident(@PathVariable Long id) {
        return ApiResponse.ok(
                "Incident cleared from active review queue. Audit record preserved.",
                violationService.archiveIncident(id)
        );
    }

    @PostMapping("/archive-queue")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> archiveQueue(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) ReviewStatus reviewStatus,
            @RequestParam(required = false) String search,
            @RequestParam(name = "confirm", required = false) String confirm
    ) {
        Map<String, Object> result = violationService.archiveQueue(studentId, examinationId, reviewStatus, search, confirm);
        int archived = result.get("archivedCount") instanceof Number n ? n.intValue() : 0;
        return ApiResponse.ok(
                "Cleared " + archived + " incident(s) from the active review queue. Audit records preserved.",
                result
        );
    }

    @GetMapping("/{id}/evidence-image")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER", "ROLE_STUDENT"})
    public ResponseEntity<byte[]> getEvidenceImage(@PathVariable Long id) {
        Violation v = violationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Violation record not found: " + id));
        SecurityUtils.resolveAuthorizedStudentId(v.getStudent().getId());
        Path path = storageService.resolveLocalPath(v.getScreenshotUrl());
        if (path == null || !Files.exists(path)) {
            throw new ResourceNotFoundException("Evidence image not found.");
        }
        try {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.IMAGE_JPEG)
                    .body(Files.readAllBytes(path));
        } catch (Exception ex) {
            throw new ResourceNotFoundException("Unable to read evidence image.");
        }
    }

    @DeleteMapping("/{id}/evidence")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Void> purgeEvidence(@PathVariable Long id) {
        violationService.purgeEvidence(id);
        return ApiResponse.ok("Evidence screenshot deleted per retention policy", null);
    }

    @GetMapping("/evidence/count")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> getEvidenceCount(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) ReviewStatus reviewStatus,
            @RequestParam(required = false) String search
    ) {
        return ApiResponse.ok(violationService.getEvidenceSummary(studentId, examinationId, reviewStatus, search));
    }

    @DeleteMapping("/evidence")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> clearAllEvidence(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) ReviewStatus reviewStatus,
            @RequestParam(required = false) String search,
            @RequestParam(name = "confirm", required = false) String confirm
    ) {
        Map<String, Object> result = violationService.clearAllEvidence(studentId, examinationId, reviewStatus, search, confirm);
        int cleared = result.get("clearedCount") instanceof Number n ? n.intValue() : 0;
        return ApiResponse.ok("Cleared " + cleared + " evidence image(s). Violation records preserved.", result);
    }
}
