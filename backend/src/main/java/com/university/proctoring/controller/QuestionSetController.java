package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.QuestionSetDto;
import com.university.proctoring.service.QuestionSetService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/question-sets")
public class QuestionSetController {

    private final QuestionSetService questionSetService;

    public QuestionSetController(QuestionSetService questionSetService) {
        this.questionSetService = questionSetService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<QuestionSetDto.SummaryResponse>>> listAll() {
        return ResponseEntity.ok(ApiResponse.ok(questionSetService.listAll()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<QuestionSetDto.DetailResponse>> getById(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(questionSetService.getById(id)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<QuestionSetDto.DetailResponse>> create(@Valid @RequestBody QuestionSetDto.SaveRequest req) {
        return ResponseEntity.ok(ApiResponse.ok("Question paper saved", questionSetService.create(req)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<QuestionSetDto.DetailResponse>> update(
        @PathVariable Long id,
        @Valid @RequestBody QuestionSetDto.SaveRequest req
    ) {
        return ResponseEntity.ok(ApiResponse.ok("Question paper updated", questionSetService.update(id, req)));
    }

    @PatchMapping("/{id}/publish")
    public ResponseEntity<ApiResponse<QuestionSetDto.SummaryResponse>> publish(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Question paper published", questionSetService.publish(id)));
    }

    @PostMapping("/{id}/duplicate")
    public ResponseEntity<ApiResponse<QuestionSetDto.DetailResponse>> duplicate(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Question paper duplicated", questionSetService.duplicate(id)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        questionSetService.delete(id);
        return ResponseEntity.ok(ApiResponse.ok("Question paper deleted", null));
    }

    @PostMapping("/import-google-forms")
    public ResponseEntity<ApiResponse<QuestionSetDto.GoogleFormsImportResponse>> importGoogleForms(
        @Valid @RequestBody QuestionSetDto.GoogleFormsImportRequest req
    ) {
        return ResponseEntity.ok(ApiResponse.ok("Google Forms import processed", questionSetService.importFromGoogleForms(req)));
    }
}
