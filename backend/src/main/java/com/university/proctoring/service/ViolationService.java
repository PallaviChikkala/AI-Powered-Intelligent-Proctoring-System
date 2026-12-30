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
    private final MasterSheetAuthorizationService masterSheetAuthService;

    public ViolationService(
            ViolationRepository violationRepository,
            ExamAttemptRepository examAttemptRepository,
            StudentRepository studentRepository,
            ExaminationRepository examinationRepository,
            AdminRepository adminRepository,
            SimpMessagingTemplate messagingTemplate,
            NotificationService notificationService,
            StorageService storageService,
            @Lazy ExamAttemptService examAttemptService,
            MasterSheetAuthorizationService masterSheetAuthService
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
        this.masterSheetAuthService = masterSheetAuthService;
    }

    private List<Violation> filterToActiveMasterSheet(List<Violation> rows) {
        Long activeBatchId = masterSheetAuthService.getAuthoritativeActiveBatchId().orElse(null);
        if (activeBatchId == null) {
            return List.of();
        }
        java.util.Set<String> validRolls = masterSheetAuthService.getNormalizedActiveRollNumbers();
        return rows.stream()
                .filter(v -> {
                    Student s = v.getStudent();
                    if (s == null) return false;
                    return java.util.Objects.equals(s.getMasterSheetBatchId(), activeBatchId)
                            && validRolls.contains(MasterSheetAuthorizationService.normalizeCode(s.getStudentCode()));
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Violation> searchActiveQueueEntities(
            Long studentId,
            Long examinationId,
            ReviewStatus reviewStatus,
            String search,
            Boolean hasEvidence,
            Boolean archived
    ) {
        String q = (search != null && !search.isBlank()) ? search.trim() : null;
        return filterToActiveMasterSheet(
                violationRepository.searchViolations(studentId, examinationId, reviewStatus, q, hasEvidence, archived)
        );
    }

    @Transactional(readOnly = true)
    public List<ViolationDto.Response> search(
            Long studentId,
            Long examinationId,
            ReviewStatus reviewStatus,
            String search
    ) {
        return search(studentId, examinationId, reviewStatus, search, null);
    }

    @Transactional(readOnly = true)
    public List<ViolationDto.Response> search(
            Long studentId,
            Long examinationId,
            ReviewStatus reviewStatus,
            String search,
            Boolean hasEvidence
    ) {
        return search(studentId, examinationId, reviewStatus, search, hasEvidence, null);
    }

    @Transactional(readOnly = true)
    public List<ViolationDto.Response> search(
            Long studentId,
            Long examinationId,
            ReviewStatus reviewStatus,
            String search,
            Boolean hasEvidence,
            Boolean archived
    ) {
        return searchActiveQueueEntities(studentId, examinationId, reviewStatus, search, hasEvidence, archived)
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

        // Idempotent event deduplication: identical eventId must NEVER create a duplicate row or increment count again
        String extEventId = (req.getEventId() != null && !req.getEventId().isBlank())
                ? req.getEventId().trim()
                : null;
        if (extEventId != null && extEventId.length() > 96) {
            extEventId = extEventId.substring(0, 96);
        }
        if (extEventId != null) {
            var existingOpt = violationRepository.findByExternalEventId(extEventId);
            if (existingOpt.isPresent()) {
                Violation existing = existingOpt.get();
                ViolationDto.Response dupDto = toDto(existing);
                dupDto.setDuplicate(Boolean.TRUE);
                if (existing.getAttempt() != null) {
                    dupDto.setTotalWarningCount((int) violationRepository.countByAttemptId(existing.getAttempt().getId()));
                }
                return dupDto;
            }
        }

        // Informational events only: copy/paste attempts and internet/connectivity changes must NEVER
        // persist as violations, increment warning counts, or trigger automatic submission.
        if (req.getViolationType() == ViolationType.COPY_PASTE_ATTEMPT
                || req.getViolationType() == ViolationType.CONNECTION_INTERRUPTED
                || req.getViolationType() == ViolationType.CONNECTION_RESTORED) {
            ViolationDto.Response infoDto = new ViolationDto.Response();
            infoDto.setAttemptId(attempt != null ? attempt.getId() : null);
            infoDto.setStudentId(student.getId());
            infoDto.setExaminationId(exam.getId());
            infoDto.setViolationType(req.getViolationType());
            infoDto.setSeverity(ViolationSeverity.LOW);
            infoDto.setSource(ViolationSource.BROWSER_TELEMETRY);
            infoDto.setDescription(
                    req.getViolationType() == ViolationType.COPY_PASTE_ATTEMPT
                            ? "Copying and pasting are disabled during this examination."
                            : "Connectivity status changed; no violation recorded."
            );
            infoDto.setEventId(extEventId);
            infoDto.setDuplicate(Boolean.TRUE);
            if (attempt != null) {
                infoDto.setTotalWarningCount((int) violationRepository.countByAttemptId(attempt.getId()));
            }
            return infoDto;
        }

        // Authoritative guardrail: do not record extra AI/browser warnings once an attempt is already closed/auto-submitted
        if (attempt != null && attempt.getStatus() != AttemptStatus.IN_PROGRESS
                && (req.getSource() == ViolationSource.AI_ENGINE || req.getSource() == ViolationSource.BROWSER_TELEMETRY)) {
            ViolationDto.Response closedDto = new ViolationDto.Response();
            closedDto.setAttemptId(attempt.getId());
            closedDto.setStudentId(student.getId());
            closedDto.setExaminationId(exam.getId());
            closedDto.setViolationType(req.getViolationType());
            closedDto.setSeverity(req.getSeverity() != null ? req.getSeverity() : ViolationSeverity.MEDIUM);
            closedDto.setSource(req.getSource());
            closedDto.setDescription(req.getDescription());
            closedDto.setEventId(extEventId);
            closedDto.setDuplicate(Boolean.TRUE);
            closedDto.setTotalWarningCount((int) violationRepository.countByAttemptId(attempt.getId()));
            return closedDto;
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
        v.setExternalEventId(extEventId);

        Violation saved;
        try {
            saved = violationRepository.saveAndFlush(v);
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
            if (extEventId != null) {
                var existingOpt = violationRepository.findByExternalEventId(extEventId);
                if (existingOpt.isPresent()) {
                    Violation existing = existingOpt.get();
                    ViolationDto.Response dupDto = toDto(existing);
                    dupDto.setDuplicate(Boolean.TRUE);
                    if (existing.getAttempt() != null) {
                        dupDto.setTotalWarningCount((int) violationRepository.countByAttemptId(existing.getAttempt().getId()));
                    }
                    return dupDto;
                }
            }
            throw ex;
        }

        int totalCount = 0;
        boolean autoSubmitted = false;
        if (attempt != null) {
            long totalForAttempt = violationRepository.countByAttemptId(attempt.getId());
            totalCount = (int) totalForAttempt;
            attempt.setViolationCount(totalCount);
            if (totalForAttempt >= maxWarnings - 1 || v.getSeverity() == ViolationSeverity.CRITICAL) {
                attempt.setRiskLevel(RiskLevel.HIGH);
            } else if (totalForAttempt >= 2 || v.getSeverity() == ViolationSeverity.HIGH) {
                attempt.setRiskLevel(RiskLevel.MEDIUM);
            }
            examAttemptRepository.save(attempt);

            // Authoritative backend enforcement: auto-submit on the 5th confirmed warning (idempotent).
            if (totalForAttempt >= maxWarnings && attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
                autoSubmitted = true;
                examAttemptService.finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, "MAXIMUM_WARNINGS_REACHED");
            }
        }

        ViolationDto.Response dto = toDto(saved);
        dto.setDuplicate(Boolean.FALSE);
        if (attempt != null) {
            dto.setTotalWarningCount(totalCount);
            // Push immediately to the student's per-attempt STOMP topic BEFORE secondary DB/notification work
            broadcastAttemptAlert(attempt, saved, totalCount, autoSubmitted);
            if (!autoSubmitted) {
                messagingTemplate.convertAndSend("/topic/monitoring", toLiveSessionView(attempt));
            }
        }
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

    public int getMaxWarnings() {
        return maxWarnings;
    }

    @Transactional
    public void attachScreenshot(Long violationId, String screenshotUrl) {
        if (violationId == null || screenshotUrl == null || screenshotUrl.isBlank()) return;
        violationRepository.findById(violationId).ifPresent(v -> {
            v.setScreenshotUrl(screenshotUrl);
            violationRepository.save(v);
        });
    }

    public void broadcastAttemptAlert(ExamAttempt attempt, Violation saved, int totalCount, boolean autoSubmitted) {
        if (attempt == null || saved == null) return;
        ViolationType type = saved.getViolationType();
        String label = ExamAttemptService.violationTypeLabel(type);
        String studentTitle = studentAlertTitle(type, label);
        String studentMessage = studentAlertMessage(type);
        java.util.Map<String, Object> alert = new java.util.LinkedHashMap<>();
        alert.put("type", "VIOLATION_ALERT");
        alert.put("attemptId", attempt.getId());
        alert.put("violationId", saved.getId());
        alert.put("eventId", saved.getExternalEventId());
        alert.put("violationType", type != null ? type.name() : "OTHER_AI_ALERT");
        alert.put("label", label);
        alert.put("title", studentTitle);
        alert.put("severity", saved.getSeverity() != null ? saved.getSeverity().name() : ViolationSeverity.HIGH.name());
        alert.put("description", saved.getDescription());
        alert.put("message", studentMessage);
        alert.put("occurredAt", saved.getOccurredAt() != null ? saved.getOccurredAt().toString() : LocalDateTime.now().toString());
        alert.put("totalWarningCount", totalCount);
        alert.put("maxWarnings", maxWarnings);
        alert.put("duplicate", Boolean.FALSE);
        alert.put("attemptStatus", attempt.getStatus().name());
        alert.put("autoSubmitted", autoSubmitted || attempt.getStatus() == AttemptStatus.AUTO_SUBMITTED);
        alert.put("deliveredAtMs", System.currentTimeMillis());
        messagingTemplate.convertAndSend("/topic/attempts/" + attempt.getId() + "/alerts", alert);
    }

    private static String studentAlertTitle(ViolationType type, String fallback) {
        if (type == null) return fallback;
        return switch (type) {
            case PHONE_DETECTED, MOBILE_PHONE_DETECTED -> "Mobile Phone Detected";
            case MULTIPLE_FACES_DETECTED, ADDITIONAL_PERSON_DETECTED -> "Another Person Detected";
            case FACE_NOT_DETECTED -> "Face Not Visible";
            case PROLONGED_LOOKING_LEFT, PROLONGED_LOOKING_RIGHT, PROLONGED_LOOKING_UP,
                 PROLONGED_LOOKING_DOWN, ABNORMAL_HEAD_POSE, SUSPICIOUS_HEAD_MOVEMENT -> "Look at Your Screen";
            case PROLONGED_LOOKING_AWAY, SUSPICIOUS_EYE_GAZE -> "Stay Focused on Screen";
            case EXCESSIVE_NOISE_DETECTED -> "Background Noise Detected";
            case MICROPHONE_DISCONNECTED -> "Microphone Disconnected";
            case SCREEN_SHARE_INTERRUPTED, SCREEN_SHARING_STOPPED -> "Screen Sharing Stopped";
            case CAMERA_DISCONNECTED -> "Camera Disconnected";
            case TAB_SWITCH_DETECTED, TAB_SWITCHING, WINDOW_FOCUS_LOST -> "Stay on Exam Tab";
            case FULL_SCREEN_EXIT -> "Full Screen Required";
            case DUPLICATE_SESSION_ATTEMPT -> "Extra Exam Tab Open";
            default -> "Examination Notice";
        };
    }

    private static String studentAlertMessage(ViolationType type) {
        if (type == null) return "Please remain focused on your examination screen.";
        return switch (type) {
            case PHONE_DETECTED, MOBILE_PHONE_DETECTED -> "Mobile phone detected. Please remove it from your surroundings.";
            case MULTIPLE_FACES_DETECTED, ADDITIONAL_PERSON_DETECTED -> "Another person has been detected. Please ensure you are alone.";
            case FACE_NOT_DETECTED -> "Please keep your face clearly visible on the camera.";
            case PROLONGED_LOOKING_LEFT, PROLONGED_LOOKING_RIGHT, PROLONGED_LOOKING_UP,
                 PROLONGED_LOOKING_DOWN, ABNORMAL_HEAD_POSE, SUSPICIOUS_HEAD_MOVEMENT -> "Please look at your screen.";
            case PROLONGED_LOOKING_AWAY, SUSPICIOUS_EYE_GAZE -> "Please focus on your examination screen.";
            case EXCESSIVE_NOISE_DETECTED -> "Background noise detected. Please maintain a quiet examination environment.";
            case MICROPHONE_DISCONNECTED -> "Your microphone is disconnected. Please reconnect it.";
            case SCREEN_SHARE_INTERRUPTED, SCREEN_SHARING_STOPPED -> "Screen sharing has stopped. Please enable it again.";
            case CAMERA_DISCONNECTED -> "Your camera is disconnected. Please reconnect it.";
            case TAB_SWITCH_DETECTED, TAB_SWITCHING, WINDOW_FOCUS_LOST -> "Please remain on the examination tab.";
            case FULL_SCREEN_EXIT -> "Please remain in full-screen mode during the examination.";
            case DUPLICATE_SESSION_ATTEMPT -> "Please close any other open examination tabs.";
            default -> "Please remain focused on your examination screen.";
        };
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
        ViolationDto.Response savedDto = toDto(violationRepository.save(v));
        messagingTemplate.convertAndSend("/topic/violations", savedDto);
        return savedDto;
    }

    @Transactional
    public ViolationDto.Response archiveIncident(Long id) {
        Violation v = violationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Violation record not found: " + id));
        if (!Boolean.TRUE.equals(v.getArchivedFromQueue())) {
            v.setArchivedFromQueue(Boolean.TRUE);
            v.setArchivedAt(LocalDateTime.now());
            v = violationRepository.save(v);
        }
        ViolationDto.Response dto = toDto(v);
        messagingTemplate.convertAndSend("/topic/violations", dto);
        return dto;
    }

    @Transactional
    public java.util.Map<String, Object> archiveQueue(
            Long studentId,
            Long examinationId,
            ReviewStatus reviewStatus,
            String search,
            String confirm
    ) {
        if (!"CLEAR_QUEUE".equals(confirm)) {
            throw new com.university.proctoring.exception.BadRequestException(
                    "Explicit confirmation token 'CLEAR_QUEUE' is required to clear incidents from the active review queue."
            );
        }
        String q = (search != null && !search.isBlank()) ? search.trim() : null;
        List<Violation> activeMatches = searchActiveQueueEntities(
                studentId, examinationId, reviewStatus, q, null, Boolean.FALSE
        );
        LocalDateTime now = LocalDateTime.now();
        int archivedCount = 0;
        for (Violation v : activeMatches) {
            if (!Boolean.TRUE.equals(v.getArchivedFromQueue())) {
                v.setArchivedFromQueue(Boolean.TRUE);
                v.setArchivedAt(now);
                archivedCount++;
            }
        }
        if (archivedCount > 0) {
            violationRepository.saveAllAndFlush(activeMatches);
            ViolationDto.Response lastDto = toDto(activeMatches.get(0));
            messagingTemplate.convertAndSend("/topic/violations", lastDto);
        }
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("archivedCount", archivedCount);
        result.put("remainingActiveCount", searchActiveQueueEntities(null, null, null, null, null, Boolean.FALSE).size());
        result.put("remainingPendingCount", searchActiveQueueEntities(null, null, ReviewStatus.PENDING_REVIEW, null, null, Boolean.FALSE).size());
        result.put("totalHistoricalCount", violationRepository.count());
        return result;
    }

    @Transactional
    public void purgeEvidence(Long violationId) {
        Violation v = violationRepository.findById(violationId)
                .orElseThrow(() -> new ResourceNotFoundException("Violation record not found: " + violationId));
        boolean changed = false;
        if (v.getScreenshotUrl() != null && !v.getScreenshotUrl().isBlank()) {
            storageService.deleteLocalFileIfPresent(v.getScreenshotUrl());
            v.setScreenshotUrl(null);
            changed = true;
        }
        if (!Boolean.TRUE.equals(v.getArchivedFromQueue())) {
            v.setArchivedFromQueue(Boolean.TRUE);
            v.setArchivedAt(LocalDateTime.now());
            changed = true;
        }
        if (changed) {
            violationRepository.saveAndFlush(v);
            messagingTemplate.convertAndSend("/topic/violations", toDto(v));
        }
    }

    public java.util.Map<String, Object> getEvidenceSummary(
            Long studentId,
            Long examinationId,
            ReviewStatus reviewStatus,
            String search
    ) {
        String q = (search != null && !search.isBlank()) ? search.trim() : null;
        boolean unfiltered = (studentId == null && examinationId == null && reviewStatus == null && q == null);
        List<Violation> matched = searchActiveQueueEntities(studentId, examinationId, reviewStatus, q, null, Boolean.FALSE);

        java.util.Set<Long> matchedAttemptIds = new java.util.HashSet<>();
        java.util.Set<String> matchedReferencedUrls = new java.util.LinkedHashSet<>();
        int referencedCount = 0;
        int existingReferencedFilesCount = 0;
        int missingReferencedCount = 0;
        int pendingReviewCount = 0;
        int confirmedCount = 0;
        int dismissedCount = 0;

        for (Violation v : matched) {
            if (v.getReviewStatus() == ReviewStatus.PENDING_REVIEW) {
                pendingReviewCount++;
            } else if (v.getReviewStatus() == ReviewStatus.REVIEWED_CONFIRMED) {
                confirmedCount++;
            } else if (v.getReviewStatus() == ReviewStatus.REVIEWED_DISMISSED) {
                dismissedCount++;
            }
            if (v.getAttempt() != null && v.getAttempt().getId() != null) {
                matchedAttemptIds.add(v.getAttempt().getId());
            }
            String url = v.getScreenshotUrl();
            if (url != null && !url.isBlank()) {
                referencedCount++;
                boolean exists = storageService.evidenceFileExists(url);
                if (exists) {
                    if (matchedReferencedUrls.add(url)) {
                        existingReferencedFilesCount++;
                    }
                } else {
                    missingReferencedCount++;
                }
            }
        }

        java.util.Set<String> allReferencedFilenames = collectReferencedEvidenceFilenames();
        int orphanedFilesCount = unfiltered
                ? storageService.countAllOrphanEvidenceFiles(allReferencedFilenames)
                : storageService.countAttemptOrphanEvidenceFiles(matchedAttemptIds, allReferencedFilenames);

        int totalAvailableImages = existingReferencedFilesCount + orphanedFilesCount;
        int clearableCount = Math.max(totalAvailableImages, matched.size());

        java.util.Map<String, Object> summary = new java.util.LinkedHashMap<>();
        summary.put("referencedCount", referencedCount);
        summary.put("existingReferencedFilesCount", existingReferencedFilesCount);
        summary.put("missingReferencedCount", missingReferencedCount);
        summary.put("orphanedFilesCount", orphanedFilesCount);
        summary.put("totalAvailableImages", totalAvailableImages);
        summary.put("clearableCount", clearableCount);
        summary.put("activeQueueCount", matched.size());
        summary.put("totalAlertsCount", matched.size());
        summary.put("pendingReviewCount", pendingReviewCount);
        summary.put("confirmedCount", confirmedCount);
        summary.put("dismissedCount", dismissedCount);
        summary.put("directories", storageService.getEvidenceDirectories());
        summary.put("unfiltered", unfiltered);
        return summary;
    }

    private java.util.Set<String> collectReferencedEvidenceFilenames() {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (Violation v : violationRepository.findAll()) {
            String url = v.getScreenshotUrl();
            if (url != null && url.startsWith("/uploads/evidence/")) {
                String name = url.substring("/uploads/evidence/".length()).trim();
                if (!name.isEmpty() && !name.contains("/") && !name.contains("\\")) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    @Transactional
    public java.util.Map<String, Object> clearAllEvidence(
            Long studentId,
            Long examinationId,
            ReviewStatus reviewStatus,
            String search,
            String confirm
    ) {
        if (!"CLEAR_ALL".equals(confirm)) {
            throw new com.university.proctoring.exception.BadRequestException(
                    "Explicit confirmation token 'CLEAR_ALL' is required to clear evidence images."
            );
        }
        String q = (search != null && !search.isBlank()) ? search.trim() : null;
        boolean unfiltered = (studentId == null && examinationId == null && reviewStatus == null && q == null);
        List<Violation> matched = searchActiveQueueEntities(studentId, examinationId, reviewStatus, q, null, Boolean.FALSE);
        int clearedCount = 0;
        int archivedRowsCount = 0;
        int deletedFilesCount = 0;
        int missingFilesCount = 0;
        int failedFilesCount = 0;
        LocalDateTime now = LocalDateTime.now();
        java.util.Set<Long> matchedAttemptIds = new java.util.HashSet<>();
        List<Violation> archivedEvents = new java.util.ArrayList<>();

        for (Violation v : matched) {
            if (v.getAttempt() != null && v.getAttempt().getId() != null) {
                matchedAttemptIds.add(v.getAttempt().getId());
            }
            String url = v.getScreenshotUrl();
            boolean fileDeleteFailed = false;
            if (url != null && !url.isBlank()) {
                com.university.proctoring.util.StorageService.FileDeleteResult res =
                        storageService.deleteEvidenceFileWithResult(url);
                if (res == com.university.proctoring.util.StorageService.FileDeleteResult.DELETED) {
                    deletedFilesCount++;
                    v.setScreenshotUrl(null);
                    clearedCount++;
                } else if (res == com.university.proctoring.util.StorageService.FileDeleteResult.MISSING) {
                    missingFilesCount++;
                    v.setScreenshotUrl(null);
                    clearedCount++;
                } else {
                    failedFilesCount++;
                    fileDeleteFailed = true;
                }
            }
            // Archive ALL matched active rows (including metadata-only "No image" rows) from the active dashboard,
            // unless file deletion failed (keep failed rows visible so errors are never hidden).
            if (!fileDeleteFailed && !Boolean.TRUE.equals(v.getArchivedFromQueue())) {
                v.setArchivedFromQueue(Boolean.TRUE);
                v.setArchivedAt(now);
                archivedRowsCount++;
                archivedEvents.add(v);
                violationRepository.save(v);
            } else if (!fileDeleteFailed && url != null && !url.isBlank()) {
                violationRepository.save(v);
            }
        }
        violationRepository.flush();

        // Push real-time removal events so every open Officer Portal removes cleared rows immediately
        for (Violation archived : archivedEvents) {
            messagingTemplate.convertAndSend("/topic/violations", toDto(archived));
        }

        // Collect filenames still referenced by any violation row (e.g., outside filter scope or failed deletes)
        java.util.Set<String> preservedFilenames = collectReferencedEvidenceFilenames();

        // Clean up orphaned evidence files (e.g., duplicate FastAPI captures) safely inside "<base>/evidence"
        java.util.Map<String, Integer> orphanStats = unfiltered
                ? storageService.purgeAllOrphanEvidenceFiles(preservedFilenames)
                : storageService.purgeAttemptEvidenceFiles(matchedAttemptIds, preservedFilenames);
        int orphanedFilesDeletedCount = orphanStats.getOrDefault("deleted", 0);
        failedFilesCount += orphanStats.getOrDefault("failed", 0);

        int remainingReferencedCount = (int) searchActiveQueueEntities(
                        studentId, examinationId, reviewStatus, q, null, Boolean.FALSE
                )
                .stream()
                .filter(v -> v.getScreenshotUrl() != null && !v.getScreenshotUrl().isBlank())
                .count();

        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("clearedCount", clearedCount);
        result.put("archivedRowsCount", archivedRowsCount);
        result.put("deletedFilesCount", deletedFilesCount);
        result.put("orphanedFilesDeletedCount", orphanedFilesDeletedCount);
        result.put("missingFilesCount", missingFilesCount);
        result.put("failedFilesCount", failedFilesCount);
        result.put("remainingReferencedCount", remainingReferencedCount);
        result.put("remainingActiveCount", searchActiveQueueEntities(null, null, null, null, null, Boolean.FALSE).size());
        return result;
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
        dto.setArchivedFromQueue(Boolean.TRUE.equals(v.getArchivedFromQueue()));
        dto.setArchivedAt(v.getArchivedAt());
        dto.setHiddenAt(v.getHiddenAt());
        dto.setReturnedAt(v.getReturnedAt());
        dto.setDurationSeconds(v.getDurationSeconds());
        dto.setIncidentNumber(v.getIncidentNumber());
        dto.setEventSource(v.getEventSource());
        dto.setEventId(v.getExternalEventId());
        dto.setMetadataJson(v.getMetadataJson());
        return dto;
    }
}
