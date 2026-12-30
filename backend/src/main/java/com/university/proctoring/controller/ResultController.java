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
        Map<String, Object> summary = resultService.setExamResultsPublication(examinationId, status);
        int published = summary.get("publishedCount") instanceof Number n ? n.intValue() : 0;
        int already = summary.get("alreadyPublishedCount") instanceof Number n ? n.intValue() : 0;
        int queued = summary.get("queuedEmailCount") instanceof Number n ? n.intValue() : 0;
        String message = status == PublicationStatus.PUBLISHED
                ? String.format("Results released (%d newly published, %d already published). %d email notification(s) queued.",
                        published, already, queued)
                : "Updated publication status for " + summary.get("updatedCount") + " result(s)";
        return ApiResponse.ok(message, summary);
    }

    @GetMapping("/exam/{examinationId}/notifications")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ResultDto.ExamEmailNotificationSummary> getEmailNotifications(@PathVariable Long examinationId) {
        return ApiResponse.ok(resultService.getEmailNotificationSummary(examinationId));
    }

    @PostMapping("/exam/{examinationId}/notifications/retry-failed")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ResultDto.ExamEmailNotificationSummary> retryFailedEmailNotifications(@PathVariable Long examinationId) {
        ResultDto.ExamEmailNotificationSummary summary = resultService.retryFailedEmails(examinationId);
        return ApiResponse.ok(
                summary.queuedNow() > 0
                        ? "Queued " + summary.queuedNow() + " failed notification email(s) for retry."
                        : "No failed notification emails to retry.",
                summary
        );
    }

    @GetMapping("/{resultId}/review")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ResultDto.StudentAnswerReviewResponse> getStudentAnswerReview(@PathVariable Long resultId) {
        return ApiResponse.ok(resultService.getStudentAnswerReview(resultId));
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

    @GetMapping("/attempt/{attemptId}/review")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ResultDto.StudentAnswerReviewResponse> getAttemptReviewForOfficer(@PathVariable Long attemptId) {
        return ApiResponse.ok(resultService.getAttemptReviewForOfficer(attemptId));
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

    @GetMapping("/analytics")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ResultDto.ExamAnalyticsResponse> getAnalytics(
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String batch,
            @RequestParam(required = false) String scoreRange
    ) {
        return ApiResponse.ok(resultService.getAnalytics(examinationId, department, batch, scoreRange));
    }

    @GetMapping("/export/excel")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String batch,
            @RequestParam(required = false) String scoreRange
    ) {
        byte[] xlsx = resultService.exportExcel(examinationId, department, batch, scoreRange);
        String filename = resultService.buildExportFilename(examinationId, "xlsx");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(xlsx);
    }

    @GetMapping("/export/csv")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<byte[]> exportCsv(@RequestParam(required = false) Long examinationId) {
        byte[] csv = resultService.exportCsv(examinationId);
        String filename = resultService.buildExportFilename(examinationId, "csv");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv);
    }

    @GetMapping("/export/pdf")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<byte[]> exportPdf(
            @RequestParam(required = false) Long examinationId,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String batch,
            @RequestParam(required = false) String scoreRange
    ) {
        byte[] pdf = resultService.exportPdf(examinationId, department, batch, scoreRange);
        String filename = resultService.buildExportFilename(examinationId, "pdf");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }
}
