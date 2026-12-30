package com.university.proctoring.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.dto.ProctoringSessionDto;
import com.university.proctoring.dto.ViolationDto;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class ProctoringMonitorService {

    private static final Logger log = LoggerFactory.getLogger(ProctoringMonitorService.class);

    private static final List<ViolationType> TAB_SWITCH_TYPES = List.of(
            ViolationType.TAB_SWITCH_DETECTED,
            ViolationType.TAB_SWITCHING
    );

    @Value("${app.proctoring.screen-share-timeout-sec:45}")
    private long screenShareTimeoutSec;

    private final ScreenShareSessionRepository screenShareRepo;
    private final PreExamCheckStateRepository preExamCheckRepo;
    private final ExamAttemptRepository attemptRepo;
    private final ExaminationRepository examinationRepo;
    private final StudentRepository studentRepo;
    private final ViolationRepository violationRepo;
    private final IdVerificationRepository idVerificationRepo;
    private final ExaminationService examinationService;
    private final ViolationService violationService;
    private final ExamAttemptService examAttemptService;
    private final NotificationService notificationService;
    private final SimpMessagingTemplate messagingTemplate;
    private final AiEngineClient aiEngineClient;
    private final OtpVerificationTokenRepository otpRepo;
    private final EmailService emailService;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    private final com.university.proctoring.util.StorageService storageService;
    private final ObjectMapper objectMapper;
    private final FaceIdentityService faceIdentityService;
    private final StudentPhotoService studentPhotoService;
    private static final java.security.SecureRandom OTP_RANDOM = new java.security.SecureRandom();
    private static final int MAX_OTP_ATTEMPTS = 5;
    private static final long OTP_TTL_MINUTES = 5;
    private static final long OTP_RESEND_COOLDOWN_SEC = 60;

    public ProctoringMonitorService(
            ScreenShareSessionRepository screenShareRepo,
            PreExamCheckStateRepository preExamCheckRepo,
            ExamAttemptRepository attemptRepo,
            ExaminationRepository examinationRepo,
            StudentRepository studentRepo,
            ViolationRepository violationRepo,
            IdVerificationRepository idVerificationRepo,
            ExaminationService examinationService,
            ViolationService violationService,
            @Lazy ExamAttemptService examAttemptService,
            NotificationService notificationService,
            SimpMessagingTemplate messagingTemplate,
            AiEngineClient aiEngineClient,
            OtpVerificationTokenRepository otpRepo,
            EmailService emailService,
            org.springframework.security.crypto.password.PasswordEncoder passwordEncoder,
            com.university.proctoring.util.StorageService storageService,
            ObjectMapper objectMapper,
            FaceIdentityService faceIdentityService,
            StudentPhotoService studentPhotoService
    ) {
        this.screenShareRepo = screenShareRepo;
        this.preExamCheckRepo = preExamCheckRepo;
        this.attemptRepo = attemptRepo;
        this.examinationRepo = examinationRepo;
        this.studentRepo = studentRepo;
        this.violationRepo = violationRepo;
        this.idVerificationRepo = idVerificationRepo;
        this.examinationService = examinationService;
        this.violationService = violationService;
        this.examAttemptService = examAttemptService;
        this.notificationService = notificationService;
        this.messagingTemplate = messagingTemplate;
        this.aiEngineClient = aiEngineClient;
        this.otpRepo = otpRepo;
        this.emailService = emailService;
        this.passwordEncoder = passwordEncoder;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
        this.faceIdentityService = faceIdentityService;
        this.studentPhotoService = studentPhotoService;
    }

    @Transactional
    public ProctoringSessionDto.ScreenShareStatusResponse startScreenShare(
            Long studentId,
            ProctoringSessionDto.ScreenShareStartRequest req
    ) {
        Long authorizedStudentId = SecurityUtils.resolveAuthorizedStudentId(studentId);
        Student student = studentRepo.findById(authorizedStudentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + authorizedStudentId));
        Examination exam = examinationRepo.findById(req.examinationId())
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + req.examinationId()));

        examinationService.reconcileStatusIfNeeded(exam);
        examinationService.assertStudentEligible(exam.getId(), student.getId());
        LocalDateTime now = LocalDateTime.now();
        if (exam.getStatus() == ExamStatus.DRAFT) {
            throw new BadRequestException("Examination has not been published yet.");
        }
        if (attemptRepo.existsByExaminationIdAndStudentIdAndStatusIn(exam.getId(), student.getId(), ExamAttemptService.FINALIZED_STATUSES)) {
            throw new ConflictException("You have already completed and submitted this examination.");
        }
        if (exam.getStatus() == ExamStatus.COMPLETED || exam.getStatus() == ExamStatus.CLOSED || exam.getStatus() == ExamStatus.EXPIRED
                || (exam.getEndTime() != null && !now.isBefore(exam.getEndTime()))) {
            throw new BadRequestException("Examination deadline has passed. Screen sharing cannot be started.");
        }

        // Prevent duplicate active sessions for the same student and examination
        List<ScreenShareSession> existingActives = screenShareRepo.findByStudentIdAndExaminationIdAndStatusIn(
                student.getId(), exam.getId(), List.of(ScreenShareStatus.ACTIVE, ScreenShareStatus.INTERRUPTED)
        );
        for (ScreenShareSession prev : existingActives) {
            prev.setStatus(ScreenShareStatus.ENDED);
            prev.setEndedAt(now);
            appendHistory(prev, "SUPERSEDED", "Superseded by a newly initialized screen-sharing session.", now);
            screenShareRepo.save(prev);
        }

        ExamAttempt attempt = null;
        if (req.attemptId() != null) {
            attempt = attemptRepo.findById(req.attemptId()).orElse(null);
            if (attempt != null && !attempt.getStudent().getId().equals(student.getId())) {
                throw new BadRequestException("Attempt ownership validation failed.");
            }
        } else {
            attempt = attemptRepo.findByExaminationIdAndStudentIdAndStatus(exam.getId(), student.getId(), AttemptStatus.IN_PROGRESS)
                    .orElse(null);
        }

        ScreenShareSession session = new ScreenShareSession();
        session.setSessionToken("SS-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        session.setStudent(student);
        session.setExamination(exam);
        session.setAttempt(attempt);
        session.setStatus(ScreenShareStatus.ACTIVE);
        session.setDisplaySurface(req.displaySurface() != null ? req.displaySurface() : "monitor");
        session.setStartedAt(now);
        session.setLastHeartbeatAt(now);
        appendHistory(session, "ACTIVE", "Screen sharing initialized by student.", now);
        session = screenShareRepo.save(session);

        if (attempt != null) {
            attempt.setScreenShareActive(true);
            attempt.setLastHeartbeatAt(now);
            attemptRepo.save(attempt);
            messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(attempt));
        }

        PreExamCheckState state = getOrCreatePreExamState(student, exam);
        state.setScreenShareVerified(true);
        state.setScreenShareVerifiedAt(now);
        preExamCheckRepo.save(state);

        return toScreenShareDto(session);
    }

    @Transactional
    public Map<String, Object> getPreExamStatus(Long examinationId, Long requestedStudentId) {
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(requestedStudentId);
        Student student = studentRepo.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        Examination exam = examinationRepo.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));
        PreExamCheckState state = getOrCreatePreExamState(student, exam);

        boolean otpDone = !Boolean.TRUE.equals(exam.getRequireIdVerification())
                || Boolean.TRUE.equals(state.getOtpVerified());

        examinationService.reconcileStatusIfNeeded(exam);
        LocalDateTime serverNow = LocalDateTime.now();
        long secondsUntilStart = 0L;
        if (exam.getStartTime() != null && serverNow.isBefore(exam.getStartTime())) {
            secondsUntilStart = Math.max(0L, java.time.Duration.between(serverNow, exam.getStartTime()).getSeconds());
        }
        long secondsUntilEnd = 0L;
        if (exam.getEndTime() != null && serverNow.isBefore(exam.getEndTime())) {
            secondsUntilEnd = Math.max(0L, java.time.Duration.between(serverNow, exam.getEndTime()).getSeconds());
        }

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("examinationId", examinationId);
        map.put("studentId", studentId);
        map.put("examStatus", exam.getStatus().name());
        map.put("examStartTime", exam.getStartTime());
        map.put("examEndTime", exam.getEndTime());
        map.put("serverTime", serverNow);
        map.put("secondsUntilStart", secondsUntilStart);
        map.put("secondsUntilEnd", secondsUntilEnd);
        map.put("canEnterExam", exam.getStatus() == com.university.proctoring.entity.enums.ExamStatus.ACTIVE
                && (exam.getStartTime() == null || !serverNow.isBefore(exam.getStartTime()))
                && (exam.getEndTime() == null || serverNow.isBefore(exam.getEndTime())));
        map.put("otpRequired", Boolean.TRUE.equals(exam.getRequireIdVerification()));
        map.put("otpVerified", otpDone);
        map.put("otpVerifiedAt", state.getOtpVerifiedAt());
        map.put("idVerified", otpDone);
        map.put("maskedEmail", maskEmail(student.getEmail()));
        map.put("smtpConfigured", emailService.isSmtpConfigured());
        map.put("cameraVerified", !Boolean.TRUE.equals(exam.getRequireCamera()) || Boolean.TRUE.equals(state.getCameraVerified()));
        map.put("micVerified", !Boolean.TRUE.equals(exam.getRequireMicrophone()) || Boolean.TRUE.equals(state.getMicVerified()));
        map.put("screenShareVerified", !Boolean.TRUE.equals(exam.getRequireScreenShare()) || Boolean.TRUE.equals(state.getScreenShareVerified()));
        map.put("cameraVerifiedAt", state.getCameraVerifiedAt());
        map.put("micVerifiedAt", state.getMicVerifiedAt());
        map.put("screenShareVerifiedAt", state.getScreenShareVerifiedAt());
        map.put("instructionsAgreed", Boolean.TRUE.equals(state.getInstructionsAgreed()));
        map.put("instructionsAgreedAt", state.getInstructionsAgreedAt());
        map.put("faceVerificationRequired", faceIdentityService.isFaceVerificationRequired());
        map.put("faceVerified", Boolean.TRUE.equals(state.getFaceVerified()));
        map.put("faceVerifiedAt", state.getFaceVerifiedAt());
        map.put("faceVerificationStatus", state.getFaceVerificationStatus() != null ? state.getFaceVerificationStatus() : "NOT_STARTED");
        map.put("faceVerificationAttempts", state.getFaceVerificationAttempts() != null ? state.getFaceVerificationAttempts() : 0);
        map.put("faceVerificationMaxAttempts", faceIdentityService.getMaxAttempts());
        map.put("faceVerificationMessage", state.getFaceVerificationMessage());
        map.put("hasOfficialPhoto", studentPhotoService.hasOfficialPhoto(studentId));
        boolean attemptFinalized = attemptRepo.existsByExaminationIdAndStudentIdAndStatusIn(
                examinationId, studentId, ExamAttemptService.FINALIZED_STATUSES
        );
        map.put("attemptFinalized", attemptFinalized);
        return map;
    }

    @Transactional
    public Map<String, Object> sendExamOtp(Long examinationId) {
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
        Student student = studentRepo.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        Examination exam = examinationRepo.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));
        examinationService.assertStudentEligible(examinationId, studentId);
        if (attemptRepo.existsByExaminationIdAndStudentIdAndStatusIn(examinationId, studentId, ExamAttemptService.FINALIZED_STATUSES)) {
            throw new ConflictException("You have already completed and submitted this examination.");
        }

        if (!Boolean.TRUE.equals(student.getActive())) {
            throw new BadRequestException("Inactive student cannot request examination OTP.");
        }
        String email = student.getEmail() != null ? student.getEmail().trim().toLowerCase() : "";
        if (email.isBlank()) {
            throw new BadRequestException("No registered email found in your Master Sheet record.");
        }
        if (!emailService.isSmtpConfigured()) {
            throw new BadRequestException(
                    "Email OTP delivery is not configured on the server. Set SMTP_USERNAME and SMTP_PASSWORD environment variables and restart the backend."
            );
        }

        String purpose = "EXAM_ENTRY:" + examinationId;
        Optional<OtpVerificationToken> prevOpt = otpRepo
                .findTopByEmailIgnoreCaseAndRoleAndPurposeAndUsedFalseOrderByLastSentAtDesc(email, "STUDENT", purpose);
        LocalDateTime now = LocalDateTime.now();
        if (prevOpt.isPresent()) {
            OtpVerificationToken prev = prevOpt.get();
            long elapsed = java.time.Duration.between(prev.getLastSentAt(), now).getSeconds();
            if (elapsed < OTP_RESEND_COOLDOWN_SEC) {
                throw new BadRequestException("Please wait " + (OTP_RESEND_COOLDOWN_SEC - elapsed) + " seconds before requesting a new OTP.");
            }
            // Invalidate previous active OTP before issuing a new one
            prev.setUsed(true);
            otpRepo.save(prev);
        }

        String otp = String.format("%06d", OTP_RANDOM.nextInt(1_000_000));
        OtpVerificationToken token = new OtpVerificationToken();
        token.setEmail(email);
        token.setRole("STUDENT");
        token.setPurpose(purpose);
        token.setOtpHash(passwordEncoder.encode(otp));
        token.setExpiresAt(now.plusMinutes(OTP_TTL_MINUTES));
        token.setLastSentAt(now);
        token.setAttempts(0);
        token.setUsed(false);
        otpRepo.save(token);

        // Send via configured SMTP; never expose OTP in API responses or logs
        emailService.sendExamOtpEmail(email, student.getFullName(), exam.getTitle(), otp);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("sent", true);
        resp.put("examinationId", examinationId);
        resp.put("maskedEmail", maskEmail(email));
        resp.put("expiresInSeconds", OTP_TTL_MINUTES * 60);
        resp.put("cooldownSeconds", OTP_RESEND_COOLDOWN_SEC);
        resp.put("message", "An OTP has been sent to " + maskEmail(email));
        return resp;
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public Map<String, Object> verifyExamOtp(Long examinationId, String submittedOtp) {
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
        Student student = studentRepo.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        Examination exam = examinationRepo.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));
        examinationService.assertStudentEligible(examinationId, studentId);

        String cleanOtp = submittedOtp != null ? submittedOtp.trim() : "";
        if (!cleanOtp.matches("^\\d{6}$")) {
            throw new BadRequestException("Enter a valid 6-digit numeric OTP.");
        }
        String email = student.getEmail().trim().toLowerCase();
        String purpose = "EXAM_ENTRY:" + examinationId;
        OtpVerificationToken token = otpRepo
                .findTopByEmailIgnoreCaseAndRoleAndPurposeAndUsedFalseOrderByLastSentAtDesc(email, "STUDENT", purpose)
                .orElseThrow(() -> new BadRequestException("No active OTP found for this examination. Please request a new OTP."));

        LocalDateTime now = LocalDateTime.now();
        if (Boolean.TRUE.equals(token.getUsed())) {
            throw new BadRequestException("This OTP has already been used. Please request a new OTP.");
        }
        if (now.isAfter(token.getExpiresAt())) {
            token.setUsed(true);
            otpRepo.save(token);
            throw new BadRequestException("This OTP has expired. Please request a new OTP.");
        }
        if (token.getAttempts() >= MAX_OTP_ATTEMPTS) {
            token.setUsed(true);
            otpRepo.save(token);
            throw new BadRequestException("Maximum incorrect OTP attempts reached. Please request a new OTP.");
        }
        if (!passwordEncoder.matches(cleanOtp, token.getOtpHash())) {
            int nextAttempts = token.getAttempts() + 1;
            token.setAttempts(nextAttempts);
            if (nextAttempts >= MAX_OTP_ATTEMPTS) {
                token.setUsed(true);
            }
            otpRepo.save(token);
            int remaining = Math.max(0, MAX_OTP_ATTEMPTS - nextAttempts);
            throw new BadRequestException(
                    remaining > 0
                            ? "Invalid OTP. " + remaining + " attempt(s) remaining."
                            : "Invalid OTP. Maximum attempts reached; please request a new OTP."
            );
        }

        // Single-use atomic mark
        token.setUsed(true);
        otpRepo.save(token);

        PreExamCheckState state = getOrCreatePreExamState(student, exam);
        state.setOtpVerified(true);
        state.setOtpVerifiedAt(now);
        state.setIdVerified(true);
        preExamCheckRepo.save(state);
        return getPreExamStatus(examinationId, studentId);
    }

    private static String maskEmail(String email) {
        if (email == null || !email.contains("@")) return "***";
        String[] parts = email.split("@", 2);
        String local = parts[0];
        String domain = parts[1];
        if (local.length() <= 2) {
            return local.charAt(0) + "*@" + domain;
        }
        return local.charAt(0) + "*".repeat(Math.min(8, Math.max(2, local.length() - 2)))
                + local.charAt(local.length() - 1) + "@" + domain;
    }

    @Transactional
    public Map<String, Object> recordCameraCheck(Long examinationId, boolean passed) {
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
        Student student = studentRepo.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        Examination exam = examinationRepo.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));

        PreExamCheckState state = getOrCreatePreExamState(student, exam);
        if (attemptRepo.existsByExaminationIdAndStudentIdAndStatusIn(examinationId, studentId, ExamAttemptService.FINALIZED_STATUSES)) {
            throw new ConflictException("You have already completed and submitted this examination.");
        }
        if (Boolean.TRUE.equals(exam.getRequireIdVerification()) && !Boolean.TRUE.equals(state.getOtpVerified())) {
            throw new BadRequestException("Complete Email OTP verification before running the camera test.");
        }

        state.setCameraVerified(passed);
        state.setCameraVerifiedAt(passed ? LocalDateTime.now() : null);
        preExamCheckRepo.save(state);
        return getPreExamStatus(examinationId, studentId);
    }

    @Transactional
    public Map<String, Object> recordMicCheck(Long examinationId, boolean passed) {
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
        Student student = studentRepo.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        Examination exam = examinationRepo.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));

        PreExamCheckState state = getOrCreatePreExamState(student, exam);
        if (attemptRepo.existsByExaminationIdAndStudentIdAndStatusIn(examinationId, studentId, ExamAttemptService.FINALIZED_STATUSES)) {
            throw new ConflictException("You have already completed and submitted this examination.");
        }
        if (Boolean.TRUE.equals(exam.getRequireCamera()) && !Boolean.TRUE.equals(state.getCameraVerified())) {
            throw new BadRequestException("Complete the camera test before running the microphone test.");
        }

        state.setMicVerified(passed);
        state.setMicVerifiedAt(passed ? LocalDateTime.now() : null);
        preExamCheckRepo.save(state);
        return getPreExamStatus(examinationId, studentId);
    }

    @Transactional
    public Map<String, Object> recordInstructionsAgreement(Long examinationId) {
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
        Student student = studentRepo.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        Examination exam = examinationRepo.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));

        examinationService.reconcileStatusIfNeeded(exam);
        examinationService.assertStudentEligible(examinationId, studentId);

        if (attemptRepo.existsByExaminationIdAndStudentIdAndStatusIn(examinationId, studentId, ExamAttemptService.FINALIZED_STATUSES)) {
            throw new ConflictException("You have already completed and submitted this examination.");
        }
        LocalDateTime now = LocalDateTime.now();
        if (exam.getStatus() == ExamStatus.COMPLETED || exam.getStatus() == ExamStatus.CLOSED || exam.getStatus() == ExamStatus.EXPIRED
                || (exam.getEndTime() != null && !now.isBefore(exam.getEndTime()))) {
            throw new BadRequestException("Examination deadline has passed.");
        }

        PreExamCheckState state = getOrCreatePreExamState(student, exam);
        if (attemptRepo.existsByExaminationIdAndStudentIdAndStatusIn(examinationId, studentId, ExamAttemptService.FINALIZED_STATUSES)) {
            throw new ConflictException("You have already completed and submitted this examination.");
        }
        // Instructions are intentionally displayed & agreed BEFORE the 4-step readiness checklist.
        state.setInstructionsAgreed(true);
        if (state.getInstructionsAgreedAt() == null) {
            state.setInstructionsAgreedAt(now);
        }
        preExamCheckRepo.save(state);
        return getPreExamStatus(examinationId, studentId);
    }

    /**
     * Intentionally NOT @Transactional across the outbound FastAPI HTTP call so live frame inference
     * never holds a DB transaction/row snapshot or overwrites concurrent violation_count increments.
     */
    /**
     * Ultra-fast head-pose + multi-face lane (FaceLandmarker only, ~15-25 ms CPU).
     * Never blocks behind slower object/phone detectors so left/right head turns warn immediately.
     */
    public Map<String, Object> analyzeLivePose(Long attemptId, byte[] imageBytes, String filename) {
        ExamAttempt attempt = attemptRepo.findByIdWithDetails(attemptId)
                .orElseThrow(() -> new ResourceNotFoundException("Attempt not found: " + attemptId));
        Long studentId = attempt.getStudent().getId();
        Long examinationId = attempt.getExamination().getId();
        SecurityUtils.resolveAuthorizedStudentId(studentId);
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            aiEngineClient.closeMonitoringSession(attemptId);
            return Map.of(
                    "ok", false,
                    "monitoringStopped", true,
                    "status", attempt.getStatus().name(),
                    "events", List.of(),
                    "immediateAlerts", List.of()
            );
        }

        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> analysis = aiEngineClient.analyzeMonitoringPose(attemptId, imageBytes, filename);
        if (analysis == null) {
            return Map.of(
                    "ok", false,
                    "aiServiceStatus", "UNAVAILABLE",
                    "headPoseDirection", "UNKNOWN",
                    "events", List.of(),
                    "immediateAlerts", List.of()
            );
        }
        if (Boolean.TRUE.equals(analysis.get("monitoringStopped"))) {
            return Map.of(
                    "ok", false,
                    "monitoringStopped", true,
                    "status", attempt.getStatus().name(),
                    "events", List.of(),
                    "immediateAlerts", List.of()
            );
        }

        List<ViolationDto.Response> emitted = new ArrayList<>();
        if (analysis.get("events") instanceof List<?> rawEvents && !rawEvents.isEmpty()) {
            for (Object evObj : rawEvents) {
                if (evObj instanceof Map<?, ?> evMap) {
                    ViolationType type = parseViolationType(String.valueOf(evMap.get("violationType")));
                    ViolationSeverity sev = parseSeverity(String.valueOf(evMap.get("severity")));
                    String desc = evMap.get("description") != null ? String.valueOf(evMap.get("description")) : type.name();
                    String shot = evMap.get("screenshotUrl") != null ? String.valueOf(evMap.get("screenshotUrl")) : null;
                    java.math.BigDecimal conf = evMap.get("confidenceScore") instanceof Number cn
                            ? java.math.BigDecimal.valueOf(cn.doubleValue())
                            : null;

                    ViolationDto.ReportRequest req = new ViolationDto.ReportRequest();
                    req.setAttemptId(attemptId);
                    req.setStudentId(studentId);
                    req.setExaminationId(examinationId);
                    req.setViolationType(type);
                    req.setSeverity(sev);
                    req.setSource(ViolationSource.AI_ENGINE);
                    req.setDescription(desc);
                    req.setScreenshotUrl(shot);
                    req.setConfidenceScore(conf);
                    req.setOccurredAt(now);
                    if (evMap.get("eventId") instanceof String eid && !eid.isBlank()) {
                        req.setEventId(eid.trim());
                    }
                    ViolationDto.Response savedDto = violationService.recordIncident(req);
                    emitted.add(savedDto);
                    if (!Boolean.TRUE.equals(savedDto.getDuplicate())
                            && savedDto.getId() != null
                            && evMap.get("evidenceBase64") instanceof String b64 && !b64.isBlank()) {
                        try {
                            byte[] rawImg = java.util.Base64.getDecoder().decode(b64);
                            String hint = type.name().toLowerCase() + "_att" + attemptId + ".jpg";
                            com.university.proctoring.util.StorageService.StoredFile stored =
                                    storageService.storeImageBytes(rawImg, "evidence", hint);
                            if (stored != null && stored.url() != null) {
                                violationService.attachScreenshot(savedDto.getId(), stored.url());
                                savedDto.setScreenshotUrl(stored.url());
                                if (shot != null && !shot.isBlank() && !shot.equals(stored.url())) {
                                    storageService.deleteLocalFileIfPresent(shot);
                                }
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        }

        Map<String, Object> out = new LinkedHashMap<>(analysis);
        out.put("persistedEvents", emitted);
        if (!emitted.isEmpty()) {
            long authoritativeWarnings = violationRepo.countByAttemptId(attemptId);
            out.put("warningCount", (int) authoritativeWarnings);
            attemptRepo.findById(attemptId).ifPresent(fresh -> out.put("attemptStatus", fresh.getStatus().name()));
        }
        return out;
    }

    public Map<String, Object> analyzeLiveFrame(Long attemptId, byte[] imageBytes, String filename) {
        ExamAttempt attempt = attemptRepo.findByIdWithDetails(attemptId)
                .orElseThrow(() -> new ResourceNotFoundException("Attempt not found: " + attemptId));
        Long studentId = attempt.getStudent().getId();
        Long examinationId = attempt.getExamination().getId();
        SecurityUtils.resolveAuthorizedStudentId(studentId);
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            aiEngineClient.closeMonitoringSession(attemptId);
            return Map.of(
                    "ok", false,
                    "monitoringStopped", true,
                    "status", attempt.getStatus().name(),
                    "events", List.of()
            );
        }

        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> analysis = aiEngineClient.analyzeMonitoringFrame(attemptId, imageBytes, filename);
        if (analysis == null) {
            log.warn("AI monitoring frame analysis returned null for attempt {}; marking aiServiceStatus=UNAVAILABLE.", attemptId);
            attemptRepo.markAiUnavailable(attemptId, now);
            try {
                attemptRepo.findByIdWithDetails(attemptId).ifPresent(fresh ->
                        messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(fresh))
                );
            } catch (Exception wsEx) {
                log.warn("Failed to broadcast UNAVAILABLE monitoring status for attempt {}: {}", attemptId, wsEx.getMessage());
            }
            return Map.of(
                    "ok", false,
                    "aiServiceStatus", "UNAVAILABLE",
                    "detectionStatus", "UNAVAILABLE",
                    "phoneDetected", false,
                    "error", "AI monitoring service did not return a response.",
                    "events", List.of()
            );
        }

        if (Boolean.TRUE.equals(analysis.get("monitoringStopped"))) {
            return Map.of(
                    "ok", false,
                    "monitoringStopped", true,
                    "status", attempt.getStatus().name(),
                    "events", List.of()
            );
        }

        int faceCount = analysis.get("faceCount") instanceof Number n ? n.intValue() : 0;
        String faceStatus = analysis.get("faceStatus") != null ? String.valueOf(analysis.get("faceStatus")) : "UNKNOWN";
        String detectionStatus = analysis.get("detectionStatus") != null ? String.valueOf(analysis.get("detectionStatus")) : "NO_PHONE";
        Double phoneConfVal = analysis.get("phoneConfidence") instanceof Number pn ? pn.doubleValue() : null;
        boolean phoneDetected = "CONFIRMED".equalsIgnoreCase(detectionStatus)
                && Boolean.TRUE.equals(analysis.get("phoneDetected"))
                && phoneConfVal != null
                && phoneConfVal > 0.0;
        boolean additionalPerson = Boolean.TRUE.equals(analysis.get("additionalPersonDetected"));
        String gazeDir = analysis.get("gazeDirection") != null ? String.valueOf(analysis.get("gazeDirection")) : "UNKNOWN";
        String headDir = analysis.get("headPoseDirection") != null ? String.valueOf(analysis.get("headPoseDirection")) : "UNKNOWN";

        // Atomic column-scoped update: NEVER overwrites violationCount, riskLevel, or status from a stale snapshot
        attemptRepo.updateLiveAiTelemetry(
                attemptId, faceCount, faceStatus, phoneDetected, additionalPerson, gazeDir, headDir, "ACTIVE", now
        );

        List<ViolationDto.Response> emitted = new ArrayList<>();
        if (analysis.get("events") instanceof List<?> rawEvents) {
            for (Object evObj : rawEvents) {
                if (evObj instanceof Map<?, ?> evMap) {
                    ViolationType type = parseViolationType(String.valueOf(evMap.get("violationType")));
                    ViolationSeverity sev = parseSeverity(String.valueOf(evMap.get("severity")));
                    String desc = evMap.get("description") != null ? String.valueOf(evMap.get("description")) : type.name();
                    String shot = evMap.get("screenshotUrl") != null ? String.valueOf(evMap.get("screenshotUrl")) : null;
                    java.math.BigDecimal conf = evMap.get("confidenceScore") instanceof Number cn
                            ? java.math.BigDecimal.valueOf(cn.doubleValue())
                            : null;

                    // Guardrail: never persist PHONE_DETECTED without a real positive model confidence.
                    if ((type == ViolationType.PHONE_DETECTED || type == ViolationType.MOBILE_PHONE_DETECTED)
                            && (conf == null || conf.compareTo(java.math.BigDecimal.ZERO) <= 0)) {
                        continue;
                    }

                    // Persist & push real-time alert FIRST so disk evidence writes never delay student warnings
                    ViolationDto.ReportRequest req = new ViolationDto.ReportRequest();
                    req.setAttemptId(attemptId);
                    req.setStudentId(studentId);
                    req.setExaminationId(examinationId);
                    req.setViolationType(type);
                    req.setSeverity(sev);
                    req.setSource(ViolationSource.AI_ENGINE);
                    req.setDescription(desc);
                    req.setScreenshotUrl(shot);
                    req.setConfidenceScore(conf);
                    req.setOccurredAt(now);
                    if (evMap.get("eventId") instanceof String eid && !eid.isBlank()) {
                        req.setEventId(eid.trim());
                    }
                    ViolationDto.Response savedDto = violationService.recordIncident(req);
                    emitted.add(savedDto);

                    // Persist base64 evidence through Spring Boot's StorageService only for non-duplicate events
                    if (!Boolean.TRUE.equals(savedDto.getDuplicate())
                            && savedDto.getId() != null
                            && evMap.get("evidenceBase64") instanceof String b64
                            && !b64.isBlank()) {
                        try {
                            byte[] rawImg = java.util.Base64.getDecoder().decode(b64);
                            String hint = type.name().toLowerCase() + "_att" + attemptId + ".jpg";
                            com.university.proctoring.util.StorageService.StoredFile stored =
                                    storageService.storeImageBytes(rawImg, "evidence", hint);
                            if (stored != null && stored.url() != null) {
                                violationService.attachScreenshot(savedDto.getId(), stored.url());
                                savedDto.setScreenshotUrl(stored.url());
                                // Remove FastAPI's duplicate file once canonical copy is stored
                                if (shot != null && !shot.isBlank() && !shot.equals(stored.url())) {
                                    storageService.deleteLocalFileIfPresent(shot);
                                }
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        }

        // Always broadcast fresh live telemetry update to officer dashboard using authoritative DB count
        ExamAttempt refreshed = attemptRepo.findByIdWithDetails(attemptId).orElse(attempt);
        int authoritativeWarningCount = (int) violationRepo.countByAttemptId(attemptId);
        try {
            messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(refreshed));
        } catch (Exception wsEx) {
            log.warn("Failed to broadcast live monitoring telemetry for attempt {}: {}", attemptId, wsEx.getMessage());
        }

        Map<String, Object> resp = new LinkedHashMap<>(analysis);
        resp.put("aiServiceStatus", "ACTIVE");
        resp.put("phoneDetected", phoneDetected);
        resp.put("persistedEvents", emitted);
        resp.put("attemptStatus", refreshed.getStatus().name());
        resp.put("warningCount", Math.max(refreshed.getViolationCount(), authoritativeWarningCount));
        resp.put("maxWarnings", violationService.getMaxWarnings());
        resp.put("deliveredAtMs", System.currentTimeMillis());
        if (refreshed.getStatus() == AttemptStatus.AUTO_SUBMITTED) {
            var summary = examAttemptService.getOrDeriveSubmissionSummary(refreshed);
            resp.put("submissionReason", refreshed.getSubmissionReason());
            resp.put("submittedAt", refreshed.getSubmittedAt());
            resp.put("submissionSummaryMessage", summary.reasonMessage());
            resp.put("violationBreakdown", summary.violationBreakdown());
            resp.put("violationTimeline", summary.violationTimeline());
        }
        return resp;
    }

    private PreExamCheckState getOrCreatePreExamState(Student student, Examination exam) {
        return preExamCheckRepo.findByStudentIdAndExaminationId(student.getId(), exam.getId())
                .orElseGet(() -> {
                    PreExamCheckState s = new PreExamCheckState();
                    s.setStudent(student);
                    s.setExamination(exam);
                    return preExamCheckRepo.save(s);
                });
    }

    private static ViolationType parseViolationType(String raw) {
        try {
            return ViolationType.valueOf(raw.trim().toUpperCase());
        } catch (Exception ex) {
            return ViolationType.OTHER_AI_ALERT;
        }
    }

    private static ViolationSeverity parseSeverity(String raw) {
        try {
            return ViolationSeverity.valueOf(raw.trim().toUpperCase());
        } catch (Exception ex) {
            return ViolationSeverity.MEDIUM;
        }
    }

    @Transactional
    public ProctoringSessionDto.ScreenShareStatusResponse heartbeat(
            String sessionToken,
            ProctoringSessionDto.ScreenShareHeartbeatRequest req
    ) {
        ScreenShareSession session = findByTokenAndAuthorize(sessionToken);
        LocalDateTime now = LocalDateTime.now();

        if (session.getStatus() == ScreenShareStatus.STOPPED || session.getStatus() == ScreenShareStatus.ENDED) {
            throw new ConflictException("Screen sharing session is already closed (" + session.getStatus() + ").");
        }
        Examination exam = examinationService.reconcileStatusIfNeeded(session.getExamination());
        boolean examClosed = exam.getStatus() == ExamStatus.DRAFT
                || exam.getStatus() == ExamStatus.COMPLETED
                || exam.getStatus() == ExamStatus.CLOSED
                || exam.getStatus() == ExamStatus.EXPIRED
                || (exam.getEndTime() != null && !now.isBefore(exam.getEndTime()));
        if (examClosed) {
            session.setStatus(ScreenShareStatus.ENDED);
            session.setEndedAt(now);
            appendHistory(session, "ENDED", "Examination is no longer active.", now);
            return toScreenShareDto(screenShareRepo.save(session));
        }

        if (!req.trackAlive()) {
            return interruptInternal(session, "Screen share video track became inactive on client.", "SCREEN_SHARE_HEARTBEAT");
        }

        if (session.getStatus() == ScreenShareStatus.INTERRUPTED) {
            session.setStatus(ScreenShareStatus.ACTIVE);
            session.setRecoveredAt(now);
            appendHistory(session, "RECOVERED", "Screen sharing recovered and confirmed active.", now);
        }
        session.setLastHeartbeatAt(now);
        if (session.getAttempt() != null) {
            ExamAttempt attempt = session.getAttempt();
            attempt.setScreenShareActive(true);
            attempt.setLastHeartbeatAt(now);
            attemptRepo.save(attempt);
        }
        return toScreenShareDto(screenShareRepo.save(session));
    }

    @Transactional
    public ProctoringSessionDto.ScreenShareStatusResponse recordInterruption(
            String sessionToken,
            ProctoringSessionDto.ScreenShareInterruptRequest req
    ) {
        ScreenShareSession session = findByTokenAndAuthorize(sessionToken);
        if (session.getStatus() == ScreenShareStatus.ENDED || session.getStatus() == ScreenShareStatus.STOPPED) {
            return toScreenShareDto(session);
        }
        String reason = (req != null && req.reason() != null && !req.reason().isBlank())
                ? req.reason()
                : "Mandatory screen sharing was stopped or interrupted during active examination.";
        String source = (req != null && req.eventSource() != null && !req.eventSource().isBlank())
                ? req.eventSource()
                : "SCREEN_SHARE_TRACK";
        return interruptInternal(session, reason, source);
    }

    @Transactional
    public ProctoringSessionDto.ScreenShareStatusResponse recoverSharing(String sessionToken) {
        ScreenShareSession session = findByTokenAndAuthorize(sessionToken);
        LocalDateTime now = LocalDateTime.now();
        session.setStatus(ScreenShareStatus.ACTIVE);
        session.setRecoveredAt(now);
        session.setLastHeartbeatAt(now);
        appendHistory(session, "RECOVERED", "Student re-initiated mandatory screen sharing.", now);
        session = screenShareRepo.save(session);

        if (session.getAttempt() != null) {
            ExamAttempt attempt = session.getAttempt();
            attempt.setScreenShareActive(true);
            attempt.setLastHeartbeatAt(now);
            attemptRepo.save(attempt);
            messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(attempt));
        }
        return toScreenShareDto(session);
    }

    @Transactional
    public ProctoringSessionDto.ScreenShareStatusResponse stopSharing(String sessionToken, boolean examEnded) {
        ScreenShareSession session = findByTokenAndAuthorize(sessionToken);
        LocalDateTime now = LocalDateTime.now();
        ScreenShareStatus target = examEnded ? ScreenShareStatus.ENDED : ScreenShareStatus.STOPPED;
        session.setStatus(target);
        session.setEndedAt(now);
        appendHistory(session, target.name(), examEnded ? "Session closed on exam completion." : "Sharing stopped.", now);
        session = screenShareRepo.save(session);

        if (session.getAttempt() != null) {
            ExamAttempt attempt = session.getAttempt();
            attempt.setScreenShareActive(false);
            attemptRepo.save(attempt);
        }
        return toScreenShareDto(session);
    }

    @Transactional(readOnly = true)
    public ProctoringSessionDto.ScreenShareStatusResponse getStatus(Long examinationId, Long requestedStudentId) {
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(requestedStudentId);
        return screenShareRepo.findTopByStudentIdAndExaminationIdOrderByIdDesc(studentId, examinationId)
                .map(this::toScreenShareDto)
                .orElse(null);
    }

    @Scheduled(fixedDelay = 10000)
    @Transactional
    public void detectHeartbeatTimeouts() {
        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(Math.max(15, screenShareTimeoutSec));
        List<ScreenShareSession> stale = screenShareRepo.findByStatusAndLastHeartbeatAtBefore(ScreenShareStatus.ACTIVE, cutoff);
        for (ScreenShareSession session : stale) {
            ExamAttempt attempt = session.getAttempt();
            if (attempt == null) {
                attempt = attemptRepo.findByExaminationIdAndStudentIdAndStatus(
                        session.getExamination().getId(), session.getStudent().getId(), AttemptStatus.IN_PROGRESS
                ).orElse(null);
                session.setAttempt(attempt);
            }
            if (attempt != null && attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
                interruptInternal(session, "Screen sharing heartbeat timed out without client signal.", "HEARTBEAT_TIMEOUT");
            }
        }
    }

    private ProctoringSessionDto.ScreenShareStatusResponse interruptInternal(
            ScreenShareSession session,
            String reason,
            String eventSource
    ) {
        // Deduplicate: do not generate repeated anomaly events for one continuous interruption
        if (session.getStatus() == ScreenShareStatus.INTERRUPTED) {
            return toScreenShareDto(session);
        }
        LocalDateTime now = LocalDateTime.now();
        session.setStatus(ScreenShareStatus.INTERRUPTED);
        session.setInterruptedAt(now);
        int count = (session.getInterruptionCount() != null ? session.getInterruptionCount() : 0) + 1;
        session.setInterruptionCount(count);
        appendHistory(session, "INTERRUPTED", reason, now);
        session = screenShareRepo.save(session);

        ExamAttempt attempt = session.getAttempt();
        if (attempt == null) {
            attempt = attemptRepo.findByExaminationIdAndStudentIdAndStatus(
                    session.getExamination().getId(), session.getStudent().getId(), AttemptStatus.IN_PROGRESS
            ).orElse(null);
            if (attempt != null) {
                session.setAttempt(attempt);
                session = screenShareRepo.save(session);
            }
        }

        if (attempt != null) {
            attempt.setScreenShareActive(false);
            attempt.setScreenShareInterruptionCount((attempt.getScreenShareInterruptionCount() != null ? attempt.getScreenShareInterruptionCount() : 0) + 1);
            attemptRepo.save(attempt);
        }

        Violation v = new Violation();
        v.setAttempt(attempt);
        v.setStudent(session.getStudent());
        v.setExamination(session.getExamination());
        v.setViolationType(ViolationType.SCREEN_SHARE_INTERRUPTED);
        v.setSeverity(ViolationSeverity.HIGH);
        v.setSource(ViolationSource.BROWSER_TELEMETRY);
        v.setDescription(reason);
        v.setIncidentNumber(count);
        v.setEventSource(eventSource);
        v.setOccurredAt(now);
        v.setMetadataJson("{\"sessionToken\":\"" + session.getSessionToken() + "\",\"interruptionNumber\":" + count + "}");
        Violation savedV = violationRepo.save(v);

        if (attempt != null) {
            long totalForAttempt = violationRepo.countByAttemptId(attempt.getId());
            int totalCount = (int) totalForAttempt;
            attempt.setViolationCount(totalCount);
            if (totalForAttempt >= violationService.getMaxWarnings()) attempt.setRiskLevel(RiskLevel.HIGH);
            else if (attempt.getRiskLevel() == RiskLevel.LOW) attempt.setRiskLevel(RiskLevel.MEDIUM);
            attemptRepo.save(attempt);
            boolean autoSub = totalForAttempt >= violationService.getMaxWarnings() && attempt.getStatus() == AttemptStatus.IN_PROGRESS;
            if (autoSub) {
                examAttemptService.finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, "MAXIMUM_WARNINGS_REACHED");
            }
            violationService.broadcastAttemptAlert(attempt, savedV, totalCount, autoSub);
            if (!autoSub) {
                messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(attempt));
            }
        }

        ViolationDto.Response vDto = violationService.toDto(savedV);
        messagingTemplate.convertAndSend("/topic/violations", vDto);
        notificationService.send(
                RecipientType.ADMIN,
                null,
                "Screen Sharing Interrupted",
                session.getStudent().getFullName() + " (" + session.getStudent().getStudentCode() + "): " + reason,
                NotificationCategory.VIOLATION
        );

        return toScreenShareDto(session);
    }

    @Transactional
    public ProctoringSessionDto.TabSwitchIncidentResponse recordTabSwitch(
            Long studentId,
            ProctoringSessionDto.TabSwitchReportRequest req
    ) {
        Long authorizedStudentId = SecurityUtils.resolveAuthorizedStudentId(studentId);
        Student student = studentRepo.findById(authorizedStudentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + authorizedStudentId));
        Examination exam = examinationRepo.findById(req.examinationId())
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + req.examinationId()));

        ExamAttempt attempt = null;
        if (req.attemptId() != null) {
            attempt = attemptRepo.findById(req.attemptId()).orElse(null);
            if (attempt != null && !attempt.getStudent().getId().equals(student.getId())) {
                throw new BadRequestException("Cannot report tab switch for another student's attempt.");
            }
        } else {
            attempt = attemptRepo.findByExaminationIdAndStudentIdAndStatus(exam.getId(), student.getId(), AttemptStatus.IN_PROGRESS)
                    .orElse(null);
        }

        if (attempt != null && attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new ConflictException("Monitoring stops after examination submission.");
        }

        LocalDateTime serverReturnedAt = LocalDateTime.now();
        long duration = req.durationSeconds() != null ? Math.max(0L, req.durationSeconds()) : 0L;
        LocalDateTime serverHiddenAt = serverReturnedAt.minusSeconds(duration);
        String source = (req.eventSource() != null && !req.eventSource().isBlank()) ? req.eventSource() : "PAGE_VISIBILITY";

        // Deduplicate burst duplicate browser events (visibilitychange + blur + focus) for the same switch
        if (attempt != null) {
            List<Violation> recentSwitches = violationRepo.findByAttemptIdAndViolationTypeInOrderByOccurredAtDesc(
                    attempt.getId(), TAB_SWITCH_TYPES
            );
            if (!recentSwitches.isEmpty()) {
                Violation last = recentSwitches.get(0);
                if (last.getOccurredAt() != null && last.getOccurredAt().isAfter(serverReturnedAt.minusSeconds(2))) {
                    int existingCount = recentSwitches.size();
                    return new ProctoringSessionDto.TabSwitchIncidentResponse(
                            last.getId(),
                            attempt.getId(),
                            exam.getId(),
                            student.getId(),
                            existingCount,
                            last.getDurationSeconds() != null ? last.getDurationSeconds() : duration,
                            last.getHiddenAt(),
                            last.getReturnedAt(),
                            last.getEventSource(),
                            "DUPLICATE_IGNORED",
                            attempt.getStatus() != AttemptStatus.IN_PROGRESS,
                            existingCount,
                            last.getDescription()
                    );
                }
            }
        }

        int incidentNum = 1;
        if (attempt != null) {
            incidentNum = (int) violationRepo.countByAttemptIdAndViolationTypeIn(attempt.getId(), TAB_SWITCH_TYPES) + 1;
        }

        String desc = req.description() != null && !req.description().isBlank()
                ? req.description()
                : (Boolean.TRUE.equals(req.incompleteClose())
                    ? "Exam page was hidden/closed unexpectedly without returning."
                    : "Exam page lost visibility (tab switch or window minimized) for " + duration + "s.");

        Violation v = new Violation();
        v.setAttempt(attempt);
        v.setStudent(student);
        v.setExamination(exam);
        v.setViolationType(ViolationType.TAB_SWITCH_DETECTED);
        v.setSeverity(duration >= 10 || incidentNum >= 3 ? ViolationSeverity.HIGH : ViolationSeverity.MEDIUM);
        v.setSource(ViolationSource.BROWSER_TELEMETRY);
        v.setDescription(desc);
        v.setHiddenAt(serverHiddenAt);
        v.setReturnedAt(Boolean.TRUE.equals(req.incompleteClose()) ? null : serverReturnedAt);
        v.setDurationSeconds(duration);
        v.setIncidentNumber(incidentNum);
        v.setEventSource(source);
        v.setOccurredAt(serverReturnedAt);
        v.setMetadataJson("{\"incidentNumber\":" + incidentNum + ",\"durationSeconds\":" + duration + ",\"incompleteClose\":" + Boolean.TRUE.equals(req.incompleteClose()) + "}");
        Violation saved = violationRepo.save(v);

        boolean autoSubmitted = false;
        String policy = exam.getTabSwitchPolicy() != null ? exam.getTabSwitchPolicy() : "WARN";
        String policyAction = policy;

        if (attempt != null) {
            attempt.setTabSwitchCount(incidentNum);
            long totalForAttempt = violationRepo.countByAttemptId(attempt.getId());
            int totalCount = (int) totalForAttempt;
            attempt.setViolationCount(totalCount);
            if (incidentNum >= 3 || totalForAttempt >= violationService.getMaxWarnings()) attempt.setRiskLevel(RiskLevel.HIGH);
            else if (attempt.getRiskLevel() == RiskLevel.LOW) attempt.setRiskLevel(RiskLevel.MEDIUM);
            attemptRepo.save(attempt);

            int maxAllowed = exam.getMaxTabSwitches() != null && exam.getMaxTabSwitches() > 0 ? exam.getMaxTabSwitches() : 3;
            boolean tabAutoSubmitEnabled = !"LOG_ONLY".equalsIgnoreCase(policy) && !"DISABLED".equalsIgnoreCase(policy);
            if (tabAutoSubmitEnabled && incidentNum >= maxAllowed && attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
                examAttemptService.submit(attempt.getId(), true, "TAB_SWITCH_LIMIT_EXCEEDED");
                autoSubmitted = true;
                policyAction = "AUTO_SUBMITTED";
            } else if (totalForAttempt >= violationService.getMaxWarnings() && attempt.getStatus() == AttemptStatus.IN_PROGRESS) {
                examAttemptService.finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, "MAXIMUM_WARNINGS_REACHED");
                autoSubmitted = true;
                policyAction = "AUTO_SUBMITTED";
            }
            violationService.broadcastAttemptAlert(attempt, saved, totalCount, autoSubmitted);
            if (!autoSubmitted) {
                messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(attempt));
            }
        }

        messagingTemplate.convertAndSend("/topic/violations", violationService.toDto(saved));
        notificationService.send(
                RecipientType.ADMIN,
                null,
                "Tab Switch Detected (#" + incidentNum + ")",
                student.getFullName() + " (" + student.getStudentCode() + ") switched tabs or minimized exam window (" + duration + "s).",
                NotificationCategory.VIOLATION
        );

        return new ProctoringSessionDto.TabSwitchIncidentResponse(
                saved.getId(),
                attempt != null ? attempt.getId() : null,
                exam.getId(),
                student.getId(),
                incidentNum,
                duration,
                serverHiddenAt,
                saved.getReturnedAt(),
                source,
                policyAction,
                autoSubmitted,
                incidentNum,
                desc
        );
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getTabSwitchHistory(Long attemptId, Long examinationId, Long requestedStudentId) {
        List<Violation> rows;
        if (attemptId != null) {
            ExamAttempt attempt = attemptRepo.findById(attemptId)
                    .orElseThrow(() -> new ResourceNotFoundException("Attempt not found: " + attemptId));
            SecurityUtils.resolveAuthorizedStudentId(attempt.getStudent().getId());
            rows = violationRepo.findByAttemptIdAndViolationTypeInOrderByOccurredAtDesc(attemptId, TAB_SWITCH_TYPES);
        } else {
            Long authStu = SecurityUtils.resolveAuthorizedStudentId(requestedStudentId);
            rows = violationRepo.findByExaminationIdAndStudentIdAndViolationTypeInOrderByOccurredAtDesc(
                    examinationId, authStu, TAB_SWITCH_TYPES
            );
        }
        return Map.of(
                "count", rows.size(),
                "incidents", rows.stream().map(violationService::toDto).toList()
        );
    }

    private ScreenShareSession findByTokenAndAuthorize(String sessionToken) {
        ScreenShareSession session = screenShareRepo.findBySessionToken(sessionToken)
                .orElseThrow(() -> new ResourceNotFoundException("Screen sharing session not found: " + sessionToken));
        SecurityUtils.resolveAuthorizedStudentId(session.getStudent().getId());
        return session;
    }

    private void appendHistory(ScreenShareSession session, String event, String details, LocalDateTime at) {
        try {
            List<Map<String, Object>> history = session.getHistoryJson() != null
                    ? objectMapper.readValue(session.getHistoryJson(), new TypeReference<>() {})
                    : new ArrayList<>();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("event", event);
            entry.put("details", details);
            entry.put("timestamp", at.toString());
            history.add(entry);
            session.setHistoryJson(objectMapper.writeValueAsString(history));
        } catch (Exception ignored) {
        }
    }

    public ProctoringSessionDto.ScreenShareStatusResponse toScreenShareDto(ScreenShareSession s) {
        return new ProctoringSessionDto.ScreenShareStatusResponse(
                s.getId(),
                s.getSessionToken(),
                s.getExamination().getId(),
                s.getAttempt() != null ? s.getAttempt().getId() : null,
                s.getStudent().getId(),
                s.getStatus(),
                s.getInterruptionCount(),
                s.getStartedAt(),
                s.getLastHeartbeatAt(),
                s.getInterruptedAt(),
                s.getRecoveredAt(),
                s.getEndedAt(),
                s.getHistoryJson(),
                LocalDateTime.now()
        );
    }
}
