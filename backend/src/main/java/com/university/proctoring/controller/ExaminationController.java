package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.ExaminationDto;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.ExaminationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/examinations")
public class ExaminationController {

    private final ExaminationService examinationService;

    public ExaminationController(ExaminationService examinationService) {
        this.examinationService = examinationService;
    }

    @GetMapping
    @RequiredRole({"ROLE_PLACEMENT_OFFICER", "ROLE_STUDENT"})
    public ApiResponse<List<ExaminationDto.Response>> listAll() {
        return ApiResponse.ok(examinationService.listAll());
    }

    @GetMapping("/student/{studentId}")
    @RequiredRole({"ROLE_STUDENT"})
    public ApiResponse<List<ExaminationDto.Response>> listForStudent(@PathVariable Long studentId) {
        return ApiResponse.ok(examinationService.listForStudent(studentId));
    }

    @GetMapping("/{id}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER", "ROLE_STUDENT"})
    public ApiResponse<ExaminationDto.Response> getById(@PathVariable Long id) {
        return ApiResponse.ok(examinationService.getById(id));
    }

    @PostMapping
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<ApiResponse<ExaminationDto.Response>> create(
            @Valid @RequestBody ExaminationDto.CreateOrUpdateRequest req
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Examination created", examinationService.create(req)));
    }

    @PutMapping("/{id}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ExaminationDto.Response> update(
            @PathVariable Long id,
            @Valid @RequestBody ExaminationDto.CreateOrUpdateRequest req
    ) {
        return ApiResponse.ok("Examination updated", examinationService.update(id, req));
    }

    @PostMapping("/{id}/publish")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ExaminationDto.Response> publish(
            @PathVariable Long id,
            @RequestParam(defaultValue = "true") boolean activateNow
    ) {
        return ApiResponse.ok("Examination published", examinationService.publish(id, activateNow));
    }

    @PostMapping("/{id}/close")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ExaminationDto.Response> close(@PathVariable Long id) {
        return ApiResponse.ok("Examination closed", examinationService.close(id));
    }

    @DeleteMapping("/{id}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Void> deleteDraft(@PathVariable Long id) {
        examinationService.deleteDraft(id);
        return ApiResponse.ok("Draft examination deleted", null);
    }
}
