package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.DashboardDto;
import com.university.proctoring.dto.StudentDto;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.service.DashboardService;
import com.university.proctoring.service.ExamAttemptService;
import com.university.proctoring.service.StudentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/students")
public class StudentController {

    private final StudentService studentService;
    private final DashboardService dashboardService;
    private final ExamAttemptService examAttemptService;

    public StudentController(
            StudentService studentService,
            DashboardService dashboardService,
            ExamAttemptService examAttemptService
    ) {
        this.studentService = studentService;
        this.dashboardService = dashboardService;
        this.examAttemptService = examAttemptService;
    }

    @GetMapping
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<StudentDto.Response>> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) Integer yearOfStudy,
            @RequestParam(required = false) Boolean active
    ) {
        return ApiResponse.ok(studentService.search(search, department, yearOfStudy, active));
    }

    @GetMapping("/branches")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<String>> listBranches() {
        return ApiResponse.ok(studentService.listDistinctBranches());
    }

    @GetMapping("/eligibility-options")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> getEligibilityOptions() {
        return ApiResponse.ok(studentService.getEligibilityOptions());
    }

    @GetMapping("/filter")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<StudentDto.Response>> filter(
            @RequestParam(required = false) String gender,
            @RequestParam(required = false) Boolean pwd,
            @RequestParam(required = false) BigDecimal minCgpa,
            @RequestParam(required = false) BigDecimal maxCgpa,
            @RequestParam(required = false) String branch,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) Integer maxActiveBacklogs,
            @RequestParam(required = false) String graduationBatch
    ) {
        return ApiResponse.ok(studentService.filterStudents(
                gender, pwd, minCgpa, maxCgpa, branch, department, maxActiveBacklogs, graduationBatch
        ));
    }

    @GetMapping("/{id}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER", "ROLE_STUDENT"})
    public ApiResponse<StudentDto.Response> getById(@PathVariable Long id) {
        Long authorizedId = SecurityUtils.resolveAuthorizedStudentId(id);
        return ApiResponse.ok(studentService.getById(authorizedId));
    }

    @GetMapping("/{id}/dashboard")
    @RequiredRole({"ROLE_STUDENT"})
    public ResponseEntity<ApiResponse<DashboardDto.StudentSummary>> getDashboard(@PathVariable Long id) {
        Long authorizedId = SecurityUtils.resolveAuthorizedStudentId(id);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0")
                .header("Pragma", "no-cache")
                .body(ApiResponse.ok(dashboardService.getStudentSummary(authorizedId)));
    }

    @GetMapping("/{id}/history")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<Map<String, Object>>> getHistory(@PathVariable Long id) {
        Long authorizedId = SecurityUtils.resolveAuthorizedStudentId(id);
        return ApiResponse.ok(examAttemptService.getStudentHistory(authorizedId));
    }

    @PostMapping
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<ApiResponse<StudentDto.Response>> create(@Valid @RequestBody StudentDto.CreateOrUpdateRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Student created successfully", studentService.create(req)));
    }

    @PutMapping("/{id}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<StudentDto.Response> update(
            @PathVariable Long id,
            @Valid @RequestBody StudentDto.CreateOrUpdateRequest req
    ) {
        return ApiResponse.ok("Student updated successfully", studentService.update(id, req));
    }

    @PatchMapping("/{id}/status")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<StudentDto.Response> setStatus(@PathVariable Long id, @RequestParam boolean active) {
        return ApiResponse.ok("Student status updated", studentService.setActiveStatus(id, active));
    }

    @DeleteMapping("/{id}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Void> delete(@PathVariable Long id) {
        studentService.delete(id);
        return ApiResponse.ok("Student deleted", null);
    }

    @PostMapping(value = "/import-csv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> importCsv(@RequestParam("file") MultipartFile file) {
        return ApiResponse.ok("CSV bulk import processed", studentService.bulkImportCsv(file));
    }
}
