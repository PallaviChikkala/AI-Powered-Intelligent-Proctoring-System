package com.university.proctoring.service;

import com.university.proctoring.dto.AiIntegrationDto;
import com.university.proctoring.dto.QuestionDto;
import com.university.proctoring.dto.StudyMaterialDto;
import com.university.proctoring.entity.StudyMaterial;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.StudyMaterialRepository;
import com.university.proctoring.util.StorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@Service
public class StudyMaterialService {

    private final StudyMaterialRepository studyMaterialRepository;
    private final QuestionRepository questionRepository;
    private final QuestionService questionService;
    private final StorageService storageService;
    private final AiEngineClient aiEngineClient;

    public StudyMaterialService(
            StudyMaterialRepository studyMaterialRepository,
            QuestionRepository questionRepository,
            QuestionService questionService,
            StorageService storageService,
            AiEngineClient aiEngineClient
    ) {
        this.studyMaterialRepository = studyMaterialRepository;
        this.questionRepository = questionRepository;
        this.questionService = questionService;
        this.storageService = storageService;
        this.aiEngineClient = aiEngineClient;
    }

    @Transactional(readOnly = true)
    public List<StudyMaterialDto.Response> listAll() {
        return studyMaterialRepository.findAllByOrderByCreatedAtDesc()
                .stream().map(this::toDto).toList();
    }

    @Transactional
    public StudyMaterialDto.Response submitFileMaterial(
            String title,
            String subject,
            MultipartFile file,
            Integer quantity,
            String difficulty
    ) {
        StorageService.StoredFile stored = storageService.storeDocument(file, "study-materials");
        String orig = stored.originalFilename() != null ? stored.originalFilename().toLowerCase() : "";
        StudyMaterialSourceType sourceType = orig.endsWith(".pdf")
                ? StudyMaterialSourceType.PDF
                : StudyMaterialSourceType.DOCX;

        StudyMaterial sm = new StudyMaterial();
        sm.setTitle(title != null && !title.isBlank() ? title.trim() : stored.originalFilename());
        sm.setSubject(subject != null && !subject.isBlank() ? subject.trim() : "General Placement");
        sm.setSourceType(sourceType);
        sm.setFileUrl(stored.url());
        sm.setOriginalFilename(stored.originalFilename());
        sm.setRequestedQuantity(quantity != null ? quantity : 10);
        sm.setTargetDifficulty(difficulty != null ? difficulty.toUpperCase() : "MIXED");
        sm.setExternalJobReference("AI-JOB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());

        StudyMaterial saved = studyMaterialRepository.save(sm);
        boolean dispatched = aiEngineClient.dispatchQuestionGenerationJob(
                saved.getId(), saved.getSourceType().name(), saved.getFileUrl(),
                saved.getSubject(), saved.getRequestedQuantity(), saved.getTargetDifficulty()
        );
        saved.setAiJobStatus(dispatched ? AiJobStatus.PROCESSING : AiJobStatus.AWAITING_REVIEW);
        saved = studyMaterialRepository.save(saved);
        return toDto(saved);
    }

    @Transactional
    public StudyMaterialDto.Response submitGoogleDriveMaterial(StudyMaterialDto.GoogleDriveGenerateRequest req) {
        if (req.getGoogleDriveUrl() == null || !req.getGoogleDriveUrl().startsWith("http")) {
            throw new BadRequestException("A valid Google Drive URL is required.");
        }
        StudyMaterial sm = new StudyMaterial();
        sm.setTitle(req.getTitle() != null && !req.getTitle().isBlank() ? req.getTitle().trim() : "Google Drive Source");
        sm.setSubject(req.getSubject() != null && !req.getSubject().isBlank() ? req.getSubject().trim() : "General Placement");
        sm.setSourceType(StudyMaterialSourceType.GOOGLE_DRIVE);
        sm.setFileUrl(req.getGoogleDriveUrl().trim());
        sm.setRequestedQuantity(req.getRequestedQuantity() != null ? req.getRequestedQuantity() : 10);
        sm.setTargetDifficulty(req.getTargetDifficulty() != null ? req.getTargetDifficulty().toUpperCase() : "MIXED");
        sm.setExternalJobReference("AI-DRV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());

        StudyMaterial saved = studyMaterialRepository.save(sm);
        boolean dispatched = aiEngineClient.dispatchQuestionGenerationJob(
                saved.getId(), saved.getSourceType().name(), saved.getFileUrl(),
                saved.getSubject(), saved.getRequestedQuantity(), saved.getTargetDifficulty()
        );
        saved.setAiJobStatus(dispatched ? AiJobStatus.PROCESSING : AiJobStatus.AWAITING_REVIEW);
        saved = studyMaterialRepository.save(saved);
        return toDto(saved);
    }

    @Transactional
    public StudyMaterialDto.Response ingestAiGeneratedQuestions(AiIntegrationDto.QuestionGenerationCallback callback) {
        StudyMaterial sm = studyMaterialRepository.findById(callback.getStudyMaterialId())
                .orElseThrow(() -> new ResourceNotFoundException("Study material job not found: " + callback.getStudyMaterialId()));
        if (callback.getExternalJobReference() != null) {
            sm.setExternalJobReference(callback.getExternalJobReference());
        }
        for (QuestionDto.CreateOrUpdateRequest qReq : callback.getQuestions()) {
            qReq.setSourceType(QuestionSourceType.AI_GENERATED);
            qReq.setApprovalStatus(ApprovalStatus.DRAFT);
            questionService.create(qReq, sm.getId());
        }
        sm.setAiJobStatus(AiJobStatus.COMPLETED);
        return toDto(studyMaterialRepository.save(sm));
    }

    public StudyMaterialDto.Response toDto(StudyMaterial sm) {
        StudyMaterialDto.Response dto = new StudyMaterialDto.Response();
        dto.setId(sm.getId());
        dto.setTitle(sm.getTitle());
        dto.setSubject(sm.getSubject());
        dto.setSourceType(sm.getSourceType());
        dto.setFileUrl(sm.getFileUrl());
        dto.setOriginalFilename(sm.getOriginalFilename());
        dto.setRequestedQuantity(sm.getRequestedQuantity());
        dto.setTargetDifficulty(sm.getTargetDifficulty());
        dto.setAiJobStatus(sm.getAiJobStatus());
        dto.setExternalJobReference(sm.getExternalJobReference());
        dto.setCreatedAt(sm.getCreatedAt());
        dto.setDraftQuestions(
                questionRepository.findByAiJobIdOrderByIdAsc(sm.getId())
                        .stream().map(questionService::toDto).toList()
        );
        return dto;
    }
}
