package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.IdVerificationDto;
import com.university.proctoring.entity.enums.VerificationStatus;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.service.IdVerificationService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/id-verification")
public class IdVerificationController {

    private final IdVerificationService idVerificationService;

    public IdVerificationController(IdVerificationService idVerificationService) {
        this.idVerificationService = idVerificationService;
    }

    @PostMapping(value = "/student/{studentId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<IdVerificationDto.Response> upload(
            @PathVariable Long studentId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "captureMethod", defaultValue = "UPLOAD") String captureMethod,
            @RequestParam(value = "examinationId", required = false) Long examinationId
    ) {
        Long authorizedId = SecurityUtils.resolveAuthorizedStudentId(studentId);
        return ApiResponse.ok("College ID submitted for verification",
                idVerificationService.submitIdCard(authorizedId, examinationId, file, captureMethod));
    }

    @GetMapping("/student/{studentId}/latest")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<IdVerificationDto.Response> getLatest(
            @PathVariable Long studentId,
            @RequestParam(value = "examinationId", required = false) Long examinationId
    ) {
        Long authorizedId = SecurityUtils.resolveAuthorizedStudentId(studentId);
        return ApiResponse.ok(idVerificationService.getLatestForStudent(authorizedId, examinationId));
    }

    @GetMapping("/{verificationId}/image")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<byte[]> getProtectedImage(@PathVariable Long verificationId) {
        byte[] bytes = idVerificationService.loadProtectedImageBytes(verificationId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.IMAGE_JPEG)
                .body(bytes);
    }

    @GetMapping
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<IdVerificationDto.Response>> listAll(
            @RequestParam(required = false) VerificationStatus status
    ) {
        return ApiResponse.ok(idVerificationService.listAll(status));
    }

    @PatchMapping("/{verificationId}/review")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<IdVerificationDto.Response> review(
            @PathVariable Long verificationId,
            @Valid @RequestBody IdVerificationDto.ReviewRequest req
    ) {
        return ApiResponse.ok("Verification status updated", idVerificationService.review(verificationId, req));
    }
}
