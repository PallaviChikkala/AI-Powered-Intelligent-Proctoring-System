package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.MasterSheetDto;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.MasterSheetService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/master-sheets")
@RequiredRole({"ROLE_PLACEMENT_OFFICER"})
public class MasterSheetController {

    private final MasterSheetService masterSheetService;

    public MasterSheetController(MasterSheetService masterSheetService) {
        this.masterSheetService = masterSheetService;
    }

    @GetMapping
    public ApiResponse<List<MasterSheetDto.BatchSummaryResponse>> listBatches() {
        return ApiResponse.ok(masterSheetService.listBatches());
    }

    @GetMapping("/{batchId}")
    public ApiResponse<MasterSheetDto.UploadReportResponse> getBatchReport(@PathVariable Long batchId) {
        return ApiResponse.ok(masterSheetService.getBatchReport(batchId));
    }

    @GetMapping("/jobs/{jobId}")
    public ApiResponse<MasterSheetDto.JobStatusResponse> getJobStatus(@PathVariable String jobId) {
        return ApiResponse.ok(masterSheetService.getJobStatus(jobId));
    }

    @GetMapping("/check-upload")
    public ApiResponse<MasterSheetDto.JobStatusResponse> checkUpload(
            @RequestParam(value = "fileSha256", required = false) String fileSha256,
            @RequestParam(value = "idempotencyKey", required = false) String idempotencyKey
    ) {
        return ApiResponse.ok(masterSheetService.checkUploadByHash(fileSha256, idempotencyKey));
    }

    @PostMapping("/unlock")
    public ApiResponse<Map<String, Object>> unlock(@RequestBody Map<String, String> body) {
        String password = body != null ? body.get("password") : null;
        return ApiResponse.ok("Master Sheet unlocked", masterSheetService.unlockMasterSheetSession(password));
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status(
            @RequestHeader(value = "X-Master-Sheet-Token", required = false) String unlockToken
    ) {
        masterSheetService.assertUnlockedSession(unlockToken);
        return ApiResponse.ok(masterSheetService.getActiveMasterSheetStatus());
    }

    @PostMapping("/reset")
    public ApiResponse<Map<String, Object>> reset(
            @RequestHeader(value = "X-Master-Sheet-Token", required = false) String unlockToken,
            @RequestBody Map<String, Object> body
    ) {
        masterSheetService.assertUnlockedSession(unlockToken);
        String password = body != null && body.get("password") != null ? String.valueOf(body.get("password")) : null;
        boolean confirmed = body != null && Boolean.TRUE.equals(body.get("confirmReset"));
        return ApiResponse.ok(
                "Master Sheet reset successfully",
                masterSheetService.resetActiveMasterSheet(password, confirmed)
        );
    }

    @GetMapping("/active-roster")
    public ApiResponse<Map<String, Object>> activeRoster(
            @RequestHeader(value = "X-Master-Sheet-Token", required = false) String unlockToken
    ) {
        masterSheetService.assertUnlockedSession(unlockToken);
        return ApiResponse.ok(masterSheetService.getActiveRosterSummary());
    }

    @PostMapping("/save-roster")
    public ApiResponse<Map<String, Object>> saveRoster(
            @RequestHeader(value = "X-Master-Sheet-Token", required = false) String unlockToken,
            @RequestBody Map<String, Object> body
    ) {
        masterSheetService.assertUnlockedSession(unlockToken);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> students = (List<Map<String, Object>>) body.getOrDefault("students", List.of());
        @SuppressWarnings("unchecked")
        List<Number> removeRaw = (List<Number>) body.getOrDefault("removeStudentIds", List.of());
        List<Long> removeIds = removeRaw.stream().map(Number::longValue).toList();
        return ApiResponse.ok("Master Sheet saved successfully", masterSheetService.saveActiveRoster(students, removeIds));
    }

    @PostMapping(value = "/upload-async", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<MasterSheetDto.JobStatusResponse>> uploadAsync(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "batchName", required = false) String batchName,
            @RequestParam(value = "activateImmediately", defaultValue = "false") boolean activateImmediately,
            @RequestParam(value = "idempotencyKey", required = false) String idempotencyKey,
            @RequestParam(value = "officerPassword", required = false) String officerPassword,
            @RequestHeader(value = "X-Master-Sheet-Token", required = false) String unlockToken
    ) {
        boolean bypassPasswordCheck = false;
        if (activateImmediately && unlockToken != null && !unlockToken.isBlank()) {
            masterSheetService.assertUnlockedSession(unlockToken);
            bypassPasswordCheck = true;
        }
        MasterSheetDto.JobStatusResponse job = masterSheetService.startUploadJob(
                file, batchName, activateImmediately, idempotencyKey,
                officerPassword, bypassPasswordCheck
        );
        HttpStatus status = job.reusedExistingBatch() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        String msg = job.reusedExistingBatch()
                ? "Existing upload job reused (duplicate retry prevented)"
                : "Master sheet upload accepted for background processing";
        return ResponseEntity.status(status).body(ApiResponse.ok(msg, job));
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<MasterSheetDto.UploadReportResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "batchName", required = false) String batchName,
            @RequestParam(value = "activateImmediately", defaultValue = "false") boolean activateImmediately,
            @RequestParam(value = "officerPassword", required = false) String officerPassword
    ) {
        return ApiResponse.ok(
                "Master sheet processed successfully",
                masterSheetService.uploadMasterSheet(file, batchName, activateImmediately, officerPassword)
        );
    }

    @GetMapping("/{batchId}/replacement-preview")
    public ApiResponse<MasterSheetDto.ReplacementPreviewResponse> replacementPreview(@PathVariable Long batchId) {
        return ApiResponse.ok(masterSheetService.previewReplacement(batchId));
    }

    @PostMapping("/{batchId}/activate-async")
    public ResponseEntity<ApiResponse<MasterSheetDto.JobStatusResponse>> activateAsync(
            @PathVariable Long batchId,
            @RequestBody(required = false) MasterSheetDto.ActivateRequest req
    ) {
        String officerPassword = req != null ? req.officerPassword() : null;
        MasterSheetDto.JobStatusResponse job = masterSheetService.startActivateBatchJob(batchId, officerPassword);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok("Master sheet replacement started", job));
    }

    @PostMapping("/{batchId}/activate")
    public ApiResponse<MasterSheetDto.UploadReportResponse> activate(
            @PathVariable Long batchId,
            @RequestBody(required = false) MasterSheetDto.ActivateRequest req
    ) {
        String officerPassword = req != null ? req.officerPassword() : null;
        return ApiResponse.ok(
                "Master sheet batch activated",
                masterSheetService.activateBatch(batchId, officerPassword)
        );
    }
}
