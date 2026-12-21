package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.QuestionDto;
import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.QuestionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/questions")
@RequiredRole({"ROLE_PLACEMENT_OFFICER"})
public class QuestionController {

    private final QuestionService questionService;

    public QuestionController(QuestionService questionService) {
        this.questionService = questionService;
    }

    @GetMapping
    public ApiResponse<List<QuestionDto.Response>> list(
            @RequestParam(required = false) String subject,
            @RequestParam(required = false) String topic,
            @RequestParam(required = false) DifficultyLevel difficulty,
            @RequestParam(required = false) QuestionSourceType sourceType,
            @RequestParam(required = false) ApprovalStatus approvalStatus
    ) {
        return ApiResponse.ok(questionService.listFiltered(subject, topic, difficulty, sourceType, approvalStatus));
    }

    @GetMapping("/{id}")
    public ApiResponse<QuestionDto.Response> getById(@PathVariable Long id) {
        return ApiResponse.ok(questionService.getById(id));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<QuestionDto.Response>> create(
            @Valid @RequestBody QuestionDto.CreateOrUpdateRequest req
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Question created", questionService.create(req, null)));
    }

    @PutMapping("/{id}")
    public ApiResponse<QuestionDto.Response> update(
            @PathVariable Long id,
            @Valid @RequestBody QuestionDto.CreateOrUpdateRequest req
    ) {
        return ApiResponse.ok("Question updated", questionService.update(id, req));
    }

    @PatchMapping("/{id}/approval")
    public ApiResponse<QuestionDto.Response> updateApproval(
            @PathVariable Long id,
            @RequestParam ApprovalStatus status
    ) {
        return ApiResponse.ok("Question approval updated", questionService.updateApproval(id, status));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        questionService.delete(id);
        return ApiResponse.ok("Question deleted", null);
    }
}
