package com.university.proctoring.integration;

import com.university.proctoring.dto.AiIntegrationDto;
import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.dto.IdVerificationDto;
import com.university.proctoring.dto.StudyMaterialDto;
import com.university.proctoring.dto.ViolationDto;
import com.university.proctoring.entity.enums.ViolationSource;
import com.university.proctoring.service.IdVerificationService;
import com.university.proctoring.service.StudyMaterialService;
import com.university.proctoring.service.ViolationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

/**
 * Dedicated REST endpoints for the external Deep Learning / AI module.
 * All incoming AI detections are strictly modeled as reviewable alerts or draft records.
 */
@RestController
@RequestMapping("/api/integration/ai")
public class AiIntegrationController {

    private final IdVerificationService idVerificationService;
    private final ViolationService violationService;
    private final StudyMaterialService studyMaterialService;

    public AiIntegrationController(
            IdVerificationService idVerificationService,
            ViolationService violationService,
            StudyMaterialService studyMaterialService
    ) {
        this.idVerificationService = idVerificationService;
        this.violationService = violationService;
        this.studyMaterialService = studyMaterialService;
    }

    @PostMapping("/id-verification")
    public ApiResponse<IdVerificationDto.Response> receiveIdVerificationResult(
            @Valid @RequestBody AiIntegrationDto.IdVerificationCallback callback
    ) {
        return ApiResponse.ok("AI ID verification callback processed",
                idVerificationService.applyAiCallback(callback));
    }

    @PostMapping("/monitoring-event")
    public ApiResponse<ViolationDto.Response> receiveMonitoringEvent(
            @Valid @RequestBody AiIntegrationDto.MonitoringEventCallback callback
    ) {
        ViolationDto.ReportRequest req = new ViolationDto.ReportRequest();
        req.setAttemptId(callback.getAttemptId());
        req.setStudentId(callback.getStudentId());
        req.setExaminationId(callback.getExaminationId());
        req.setViolationType(callback.getViolationType());
        req.setSeverity(callback.getSeverity());
        req.setSource(ViolationSource.AI_ENGINE);
        req.setDescription(callback.getDescription());
        req.setScreenshotUrl(callback.getScreenshotUrl());
        req.setConfidenceScore(callback.getConfidenceScore());
        req.setOccurredAt(callback.getOccurredAt());
        return ApiResponse.ok("AI monitoring alert recorded for human review",
                violationService.recordIncident(req));
    }

    @PostMapping("/question-generation/callback")
    public ApiResponse<StudyMaterialDto.Response> receiveGeneratedQuestions(
            @Valid @RequestBody AiIntegrationDto.QuestionGenerationCallback callback
    ) {
        return ApiResponse.ok("AI-generated draft questions staged for officer approval",
                studyMaterialService.ingestAiGeneratedQuestions(callback));
    }
}
