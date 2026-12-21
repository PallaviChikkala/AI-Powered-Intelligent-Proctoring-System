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

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<StudyMaterialDto.Response> uploadFile(
            @RequestParam(required = false) String title,
            @RequestParam(required = false) String subject,
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "10") Integer quantity,
            @RequestParam(defaultValue = "MIXED") String difficulty
    ) {
        return ApiResponse.ok("Study material uploaded and queued for AI question generation",
                studyMaterialService.submitFileMaterial(title, subject, file, quantity, difficulty));
    }

    @PostMapping("/google-drive")
    public ApiResponse<StudyMaterialDto.Response> submitGoogleDrive(
            @RequestBody StudyMaterialDto.GoogleDriveGenerateRequest req
    ) {
        return ApiResponse.ok("Google Drive resource queued for AI question generation",
                studyMaterialService.submitGoogleDriveMaterial(req));
    }
}
