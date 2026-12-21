package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.entity.enums.PublicationStatus;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.ResultService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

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
        return ApiResponse.ok(resultService.getByStudent(studentId));
    }

    @PatchMapping("/{resultId}/publication")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<ResultDto.Response> setPublication(
            @PathVariable Long resultId,
            @RequestParam PublicationStatus status
    ) {
        return ApiResponse.ok("Result publication updated", resultService.togglePublication(resultId, status));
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
