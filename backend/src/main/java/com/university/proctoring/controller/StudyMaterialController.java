package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.StudyMaterialDto;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.StudyMaterialService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/study-materials")
@RequiredRole({"ROLE_PLACEMENT_OFFICER"})
public class StudyMaterialController {

    private final StudyMaterialService studyMaterialService;

    public StudyMaterialController(StudyMaterialService studyMaterialService) {
        this.studyMaterialService = studyMaterialService;
    }

    @GetMapping
    public ApiResponse<List<StudyMaterialDto.Response>> listAll() {
        return ApiResponse.ok(studyMaterialService.listAll());
    }

    @GetMapping("/{id}")
    public ApiResponse<StudyMaterialDto.Response> getById(@PathVariable Long id) {
        return ApiResponse.ok(studyMaterialService.getById(id));
    }

    @GetMapping("/ai-health")
    public ApiResponse<java.util.Map<String, Object>> aiHealth() {
        return ApiResponse.ok(studyMaterialService.checkAiHealth());
    }

    @PostMapping(value = "/extract-pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<StudyMaterialDto.Response> extractPdf(
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String subject,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) Integer startQuestion,
            @RequestParam(required = false) Integer endQuestion,
            @RequestParam(required = false) String individualNumbers
    ) {
        return ApiResponse.ok("Exact questions extracted from document",
                studyMaterialService.extractQuestionDocument(title, subject, file, startQuestion, endQuestion, individualNumbers));
    }

    @PostMapping(value = "/extract-document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<StudyMaterialDto.Response> extractDocument(
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String subject,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) Integer startQuestion,
            @RequestParam(required = false) Integer endQuestion,
            @RequestParam(required = false) String individualNumbers
    ) {
        return ApiResponse.ok("Exact questions extracted from document",
                studyMaterialService.extractQuestionDocument(title, subject, file, startQuestion, endQuestion, individualNumbers));
    }

    @GetMapping("/{id}/pages/{pageNumber}")
    public org.springframework.http.ResponseEntity<byte[]> renderSourcePdfPage(
            @PathVariable Long id,
            @PathVariable int pageNumber,
            @RequestParam(defaultValue = "150") int dpi
    ) {
        byte[] png = studyMaterialService.renderSourcePdfPage(id, pageNumber, dpi);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .body(png);
    }

    @PostMapping(value = "/coverage-plan", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<java.util.Map<String, Object>> coveragePlan(
            @RequestParam(value = "files", required = false) List<MultipartFile> files,
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(defaultValue = "9") Integer quantity,
            @RequestParam(defaultValue = "MIXED") String difficulty
    ) {
        List<MultipartFile> allFiles = new java.util.ArrayList<>();
        if (files != null) {
            files.stream().filter(f -> f != null && !f.isEmpty()).forEach(allFiles::add);
        }
        if (file != null && !file.isEmpty()) {
            allFiles.add(file);
        }
        return ApiResponse.ok("Document coverage plan computed",
                studyMaterialService.previewCoveragePlan(allFiles, quantity, difficulty));
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<StudyMaterialDto.Response> uploadFile(
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String subject,
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "files", required = false) List<MultipartFile> files,
            @RequestParam(defaultValue = "10") Integer quantity,
            @RequestParam(defaultValue = "MIXED") String difficulty,
            @RequestParam(required = false) String questionTypes,
            @RequestParam(defaultValue = "2") Integer marksPerQuestion,
            @RequestParam(required = false) String topics
    ) {
        List<MultipartFile> allFiles = new java.util.ArrayList<>();
        if (files != null) {
            files.stream().filter(f -> f != null && !f.isEmpty()).forEach(allFiles::add);
        }
        if (file != null && !file.isEmpty()) {
            allFiles.add(file);
        }
        return ApiResponse.ok("AI question generation completed from uploaded documents",
                studyMaterialService.submitBatchMaterial(title, subject, allFiles, quantity, difficulty, questionTypes, marksPerQuestion, topics));
    }

    @PostMapping("/google-drive")
    public ApiResponse<StudyMaterialDto.Response> submitGoogleDrive(
            @RequestBody StudyMaterialDto.GoogleDriveGenerateRequest req
    ) {
        return ApiResponse.ok("Google Drive resource queued for AI question generation",
                studyMaterialService.submitGoogleDriveMaterial(req));
    }
}
