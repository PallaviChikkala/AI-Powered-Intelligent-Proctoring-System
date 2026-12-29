package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.QuestionDto;
import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.QuestionService;
import com.university.proctoring.service.StudyMaterialService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/questions")
@RequiredRole({"ROLE_PLACEMENT_OFFICER"})
public class QuestionController {

    private final QuestionService questionService;
    private final StudyMaterialService studyMaterialService;

    public QuestionController(QuestionService questionService, StudyMaterialService studyMaterialService) {
        this.questionService = questionService;
        this.studyMaterialService = studyMaterialService;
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

    @PostMapping("/approve-all")
    public ApiResponse<java.util.Map<String, Object>> approveAll(
            @RequestBody(required = false) java.util.Map<String, List<Long>> body
    ) {
        List<Long> ids = body != null ? body.get("questionIds") : null;
        java.util.Map<String, Object> summary = questionService.approveAll(ids);
        return ApiResponse.ok(summary.get("approvedCount") + " question(s) approved.", summary);
    }

    @PostMapping("/{id}/regenerate")
    public ApiResponse<QuestionDto.Response> regenerate(@PathVariable Long id) {
        return ApiResponse.ok("Question regenerated via AI", studyMaterialService.regenerateQuestion(id));
    }

    @PostMapping("/{id}/regenerate-image")
    public ApiResponse<QuestionDto.Response> regenerateImage(@PathVariable Long id) {
        return ApiResponse.ok("Question diagram regenerated", studyMaterialService.regenerateQuestionImage(id));
    }

    @PostMapping(value = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<QuestionDto.Response> uploadImage(
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file
    ) {
        return ApiResponse.ok("Question image uploaded", questionService.uploadImage(id, file));
    }

    @GetMapping("/{id}/image")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER", "ROLE_STUDENT"})
    public ResponseEntity<byte[]> getImage(@PathVariable Long id) {
        QuestionService.ImagePayload payload = questionService.loadProtectedImage(id);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().mustRevalidate())
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .body(payload.bytes());
    }

    @DeleteMapping("/{id}/image")
    public ApiResponse<QuestionDto.Response> deleteImage(@PathVariable Long id) {
        return ApiResponse.ok("Question image removed", questionService.removeImage(id));
    }

    @GetMapping("/{id}/images/{index}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER", "ROLE_STUDENT"})
    public ResponseEntity<byte[]> getAdditionalImage(@PathVariable Long id, @PathVariable int index) {
        QuestionService.ImagePayload payload = questionService.loadProtectedAdditionalImage(id, index);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().mustRevalidate())
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .body(payload.bytes());
    }

    @DeleteMapping("/{id}/images/{index}")
    public ApiResponse<QuestionDto.Response> deleteAdditionalImage(@PathVariable Long id, @PathVariable int index) {
        return ApiResponse.ok("Additional question image removed", questionService.removeAdditionalImage(id, index));
    }

    @PostMapping(value = "/{id}/option-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<java.util.Map<String, String>> uploadOptionImage(
            @PathVariable Long id,
            @RequestParam("file") MultipartFile file
    ) {
        return ApiResponse.ok("Option image uploaded", questionService.uploadOptionImage(id, file));
    }

    @GetMapping("/{id}/option-images/{filename:.+}")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER", "ROLE_STUDENT"})
    public ResponseEntity<byte[]> getOptionImage(@PathVariable Long id, @PathVariable String filename) {
        QuestionService.ImagePayload payload = questionService.loadProtectedOptionImage(id, filename);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().mustRevalidate())
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .body(payload.bytes());
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        questionService.delete(id);
        return ApiResponse.ok("Question deleted", null);
    }
}
