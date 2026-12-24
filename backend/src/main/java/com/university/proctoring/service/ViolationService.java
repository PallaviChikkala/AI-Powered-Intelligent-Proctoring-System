package com.university.proctoring.service;

import com.university.proctoring.dto.MonitoringDto;
import com.university.proctoring.dto.ViolationDto;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.*;
import com.university.proctoring.util.StorageService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class ViolationService {

    public static final int DEFAULT_MAX_WARNINGS = 5;

    @Value("${app.proctoring.max-warnings:5}")
    private int maxWarnings = DEFAULT_MAX_WARNINGS;

    private final ViolationRepository violationRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final StudentRepository studentRepository;
    private final ExaminationRepository examinationRepository;
    private final AdminRepository adminRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final NotificationService notificationService;
    private final StorageService storageService;
    private final ExamAttemptService examAttemptService;

    public ViolationService(
            ViolationRepository violationRepository,
            ExamAttemptRepository examAttemptRepository,
            StudentRepository studentRepository,
            ExaminationRepository examinationRepository,
            AdminRepository adminRepository,
            SimpMessagingTemplate messagingTemplate,
            NotificationService notificationService,
            StorageService storageService,
            @Lazy ExamAttemptService examAttemptService
    ) {
        this.violationRepository = violationRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.studentRepository = studentRepository;
        this.examinationRepository = examinationRepository;
        this.adminRepository = adminRepository;
        this.messagingTemplate = messagingTemplate;
        this.notificationService = notificationService;
        this.storageService = storageService;
        this.examAttemptService = examAttemptService;
    }

    @Transactional(readOnly = true)
    public List<ViolationDto.Response> search(
            Long studentId,
            Long examinationId,
            ReviewStatus reviewStatus,
            String search
    ) {
        String q = (search != null && !search.isBlank()) ? search.trim() : null;
        return violationRepository.searchViolations(studentId, examinationId, reviewStatus, q)
                .stream().map(this::toDto).toList();
    }

    @Transactional
    public ViolationDto.Response recordIncident(ViolationDto.ReportRequest req) {
        Student student = studentRepository.findById(req.getStudentId())
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + req.getStudentId()));
        Examination exam = examinationRepository.findById(req.getExaminationId())
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + req.getExaminationId()));

        ExamAttempt attempt = null;
        if (req.getAttemptId() != null) {
            attempt = examAttemptRepository.findById(req.getAttemptId()).orElse(null);
        } else {
            attempt = examAttemptRepository
                    .findByExaminationIdAndStudentIdAndStatus(exam.getId(), student.getId(), AttemptStatus.IN_PROGRESS)
                    .orElse(null);
        }

        Violation v = new Violation();
        v.setAttempt(attempt);
        v.setStudent(student);
        v.setExamination(exam);
        v.setViolationType(req.getViolationType());
        v.setSeverity(req.getSeverity() != null ? req.getSeverity() : ViolationSeverity.MEDIUM);
        v.setSource(req.getSource() != null ? req.getSource() : ViolationSource.AI_ENGINE);
        v.setDescription(req.getDescription());
        v.setScreenshotUrl(req.getScreenshotUrl());
        v.setConfidenceScore(req.getConfidenceScore());
        v.setReviewStatus(ReviewStatus.PENDING_REVIEW);
        v.setOccurredAt(req.getOccurredAt() != null ? req.getOccurredAt() : LocalDateTime.now());

        Violation saved = violationRepository.save(v);

        if (attempt != null) {
            long totalForAttempt = violationRepository.countByAttemptId(attempt.getId());
            attempt.setViolationCount((int) totalForAttempt);
            if (totalForAttempt >= maxWarnings - 1 || v.getSeverity() == ViolationSeverity.CRITICAL) {
                attempt.setRiskLevel(RiskLevel.HIGH);
            } else if (totalForAttempt >= 2 || v.getSeverity() == ViolationSeverity.HIGH) {
                attempt.setRiskLevel(RiskLevel.MEDIUM);
            }
            examAttemptRepository.save(attempt);

            // Authoritative backend enforcement: auto-submit on the 5th confirmed warning (idempotent).
            if (totalForAttempt >= maxWarnings && attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
                examAttemptService.finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, "MAXIMUM_WARNINGS_REACHED");
            } else {
                messagingTemplate.convertAndSend("/topic/monitoring", toLiveSessionView(attempt));
            }
        }

        ViolationDto.Response dto = toDto(saved);
        messagingTemplate.convertAndSend("/topic/violations", dto);
        notificationService.send(
                RecipientType.ADMIN,
                null,
                "Proctoring Alert: " + req.getViolationType().name().replace('_', ' '),
                student.getFullName() + " (" + student.getStudentCode() + ") triggered a reviewable alert during " + exam.getTitle() + ".",
                NotificationCategory.VIOLATION
        );
        return dto;
    }

    @Transactional
    public ViolationDto.Response reviewIncident(Long id, ViolationDto.ReviewRequest req) {
        Violation v = violationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Violation record not found: " + id));
        v.setReviewStatus(req.getReviewStatus());
        v.setReviewerRemarks(req.getReviewerRemarks());
        v.setReviewedAt(LocalDateTime.now());
        if (req.getAdminId() != null) {
            v.setReviewedBy(adminRepository.findById(req.getAdminId()).orElse(null));
        }
        return toDto(violationRepository.save(v));
    }

    @Transactional
    public void purgeEvidence(Long violationId) {
        Violation v = violationRepository.findById(violationId)
                .orElseThrow(() -> new ResourceNotFoundException("Violation record not found: " + violationId));
        if (v.getScreenshotUrl() != null) {
            storageService.deleteLocalFileIfPresent(v.getScreenshotUrl());
            v.setScreenshotUrl(null);
            violationRepository.save(v);
        }
    }

    public MonitoringDto.LiveSessionView toLiveSessionView(ExamAttempt a) {
        MonitoringDto.LiveSessionView view = new MonitoringDto.LiveSessionView();
        view.setAttemptId(a.getId());
        view.setStudentId(a.getStudent().getId());
        view.setStudentCode(a.getStudent().getStudentCode());
        view.setStudentName(a.getStudent().getFullName());
        view.setDepartment(a.getStudent().getDepartment());
        view.setBranch(a.getStudent().getBranch());
        view.setExaminationId(a.getExamination().getId());
        view.setExamCode(a.getExamination().getExamCode());
        view.setExaminationName(a.getExamination().getTitle());
        view.setAttemptStatus(a.getStatus());
        view.setCameraActive(a.getCameraActive());
        view.setMicrophoneActive(a.getMicrophoneActive());
        view.setScreenShareActive(a.getScreenShareActive());
        view.setIncidentCount(a.getViolationCount());
        view.setRiskStatus(a.getRiskLevel());
        view.setStartedAt(a.getStartedAt());
        view.setExpiresAt(a.getExpiresAt());
        view.setLastHeartbeatAt(a.getLastHeartbeatAt());
        view.setTabSwitchCount(a.getTabSwitchCount());
        view.setScreenShareInterruptionCount(a.getScreenShareInterruptionCount());
        view.setLiveFaceCount(a.getLiveFaceCount());
        view.setLiveFaceStatus(a.getLiveFaceStatus());
        view.setLivePhoneDetected(a.getLivePhoneDetected());
        view.setLiveAdditionalPersonDetected(a.getLiveAdditionalPersonDetected());
        view.setLiveGazeDirection(a.getLiveGazeDirection());
        view.setLiveHeadPoseDirection(a.getLiveHeadPoseDirection());
        view.setAiServiceStatus(a.getAiServiceStatus());
        view.setAiLastAnalyzedAt(a.getAiLastAnalyzedAt());
        return view;
    }

    public ViolationDto.Response toDto(Violation v) {
        ViolationDto.Response dto = new ViolationDto.Response();
        dto.setId(v.getId());
        dto.setAttemptId(v.getAttempt() != null ? v.getAttempt().getId() : null);
        dto.setStudentId(v.getStudent().getId());
        dto.setStudentCode(v.getStudent().getStudentCode());
        dto.setStudentName(v.getStudent().getFullName());
        dto.setDepartment(v.getStudent().getDepartment());
        dto.setExaminationId(v.getExamination().getId());
        dto.setExamCode(v.getExamination().getExamCode());
        dto.setExaminationTitle(v.getExamination().getTitle());
        dto.setViolationType(v.getViolationType());
        dto.setSeverity(v.getSeverity());
        dto.setSource(v.getSource());
        dto.setDescription(v.getDescription());
        dto.setScreenshotUrl(v.getScreenshotUrl());
        dto.setConfidenceScore(v.getConfidenceScore());
        dto.setReviewStatus(v.getReviewStatus());
        dto.setReviewerRemarks(v.getReviewerRemarks());
        dto.setOccurredAt(v.getOccurredAt());
        dto.setReviewedAt(v.getReviewedAt());
        dto.setHiddenAt(v.getHiddenAt());
        dto.setReturnedAt(v.getReturnedAt());
        dto.setDurationSeconds(v.getDurationSeconds());
        dto.setIncidentNumber(v.getIncidentNumber());
        dto.setEventSource(v.getEventSource());
        dto.setMetadataJson(v.getMetadataJson());
        return dto;
    }
}
