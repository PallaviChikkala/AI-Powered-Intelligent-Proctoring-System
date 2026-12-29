package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.ExaminationDto;
import com.university.proctoring.dto.QuestionDto;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.security.SecurityUtils;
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
        if (SecurityUtils.isStudent()) {
            Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
            return ApiResponse.ok(examinationService.listForStudent(studentId));
        }
        return ApiResponse.ok(examinationService.listAll());
    }

    @GetMapping("/student/{studentId}")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<ApiResponse<List<ExaminationDto.Response>>> listForStudent(@PathVariable Long studentId) {
        Long authorizedId = SecurityUtils.resolveAuthorizedStudentId(studentId);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0")
                .header("Pragma", "no-cache")
                .body(ApiResponse.ok(examinationService.listForStudent(authorizedId)));
    }

    @GetMapping("/{id}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER", "ROLE_STUDENT"})
    public ApiResponse<ExaminationDto.Response> getById(@PathVariable Long id) {
        if (SecurityUtils.isStudent()) {
            Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
            examinationService.assertStudentEligible(id, studentId);
            return ApiResponse.ok(examinationService.getByIdForStudent(id, studentId));
        }
        return ApiResponse.ok(examinationService.getById(id));
    }

    @GetMapping("/{id}/questions")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<QuestionDto.Response>> getExamQuestions(@PathVariable Long id) {
        return ApiResponse.ok(examinationService.getQuestionsForExam(id));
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
    public ApiResponse<ExaminationDto.Response> publish(@PathVariable Long id) {
        return ApiResponse.ok("Examination published and scheduled automatically", examinationService.publish(id));
    }

    @DeleteMapping("/{id}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<java.util.Map<String, Object>> deleteExamination(@PathVariable Long id) {
        java.util.Map<String, Object> result = examinationService.deleteExamination(id);
        return ApiResponse.ok("Examination deleted successfully", result);
    }

    @PostMapping("/delete-all")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<java.util.Map<String, Object>> deleteAllExaminationsWithPassword(
            @Valid @RequestBody ExaminationDto.DeleteAllRequest req
    ) {
        java.util.Map<String, Object> result = examinationService.deleteAllExaminationsWithPassword(req.password());
        int deleted = result.get("deletedCount") instanceof Number n ? n.intValue() : 0;
        int skipped = result.get("skippedActiveCount") instanceof Number n ? n.intValue() : 0;
        String msg = skipped > 0
                ? "Deleted " + deleted + " examination(s). Skipped " + skipped + " active examination(s)."
                : "Deleted " + deleted + " examination(s).";
        return ApiResponse.ok(msg, result);
    }

    @DeleteMapping
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<java.util.Map<String, Object>> deleteAllExaminations(
            @RequestParam(name = "confirm", required = false) String confirm
    ) {
        return ApiResponse.ok(examinationService.deleteAllExaminations(confirm));
    }
}
