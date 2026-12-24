package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.entity.enums.PublicationStatus;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.service.ResultService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/results")
public class ResultController {

    private final ResultService resultService;

    public ResultController(ResultService resultService) {
        this.resultService = resultService;
    }

    @GetMapping
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<ResultDto.Response>> listAll(@RequestParam(required = false) Long examinationId) {
        return ApiResponse.ok(resultService.getAll(examinationId));
    }

    @GetMapping("/student/{studentId}")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<ResultDto.Response>> listForStudent(@PathVariable Long studentId) {
        Long authorizedId = SecurityUtils.resolveAuthorizedStudentId(studentId);
        return ApiResponse.ok(resultService.getByStudent(authorizedId));
    }

    @PatchMapping("/{resultId}/publication")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ResultDto.Response> setPublication(
            @PathVariable Long resultId,
            @RequestParam PublicationStatus status
    ) {
        return ApiResponse.ok("Result publication updated", resultService.togglePublication(resultId, status));
    }

    @PostMapping("/exam/{examinationId}/publication")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> setExamPublication(
            @PathVariable Long examinationId,
            @RequestParam PublicationStatus status
    ) {
        int count = resultService.setExamResultsPublication(examinationId, status);
        return ApiResponse.ok("Updated publication status for " + count + " results",
                Map.of("examinationId", examinationId, "status", status, "updatedCount", count));
    }

    @GetMapping("/exam/{examinationId}/report")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ResultDto.OfficerExamReportResponse> getExamReport(@PathVariable Long examinationId) {
        return ApiResponse.ok(resultService.getOfficerExamReport(examinationId));
    }

    @GetMapping("/attempt/{attemptId}/answers")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<List<ResultDto.AnswerDetailView>> getAttemptAnswers(@PathVariable Long attemptId) {
        return ApiResponse.ok(resultService.getAttemptAnswersForOfficer(attemptId));
    }

    @PatchMapping("/attempt/{attemptId}/answers/{answerId}/grade")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ResultDto.AnswerDetailView> gradeSubjective(
            @PathVariable Long attemptId,
            @PathVariable Long answerId,
            @Valid @RequestBody ResultDto.SubjectiveGradeRequest req
    ) {
        return ApiResponse.ok("Answer graded and score updated", resultService.gradeSubjectiveAnswer(attemptId, answerId, req));
    }

    @GetMapping("/export/csv")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<byte[]> exportCsv(@RequestParam(required = false) Long examinationId) {
        byte[] csv = resultService.exportCsv(examinationId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=placement-results.csv")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv);
    }

    @GetMapping("/export/pdf")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<byte[]> exportPdf(@RequestParam(required = false) Long examinationId) {
        byte[] pdf = resultService.exportPdf(examinationId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=placement-results-report.pdf")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }
}
