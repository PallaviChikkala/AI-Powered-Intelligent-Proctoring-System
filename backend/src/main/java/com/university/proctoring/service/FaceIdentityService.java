package com.university.proctoring.service;

import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.NotificationCategory;
import com.university.proctoring.entity.enums.RecipientType;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.AuthenticatedUser;
import com.university.proctoring.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class FaceIdentityService {

    private static final Logger log = LoggerFactory.getLogger(FaceIdentityService.class);

    public static final String MSG_SUCCESS = "Identity Verified Successfully";
    public static final String MSG_NO_FACE = "Your face could not be detected clearly. Please adjust your camera and try again.";
    public static final String MSG_FAILED = "Identity verification could not be completed. Please try again.";
    public static final String MSG_NO_PHOTO = "Your official photograph is not available. Please contact the examination officer.";

    private static final List<AttemptStatus> FINALIZED_STATUSES = List.of(
            AttemptStatus.SUBMITTED, AttemptStatus.AUTO_SUBMITTED, AttemptStatus.TERMINATED
    );

    @Value("${app.proctoring.require-face-verification:true}")
    private boolean requireFaceVerification;

    @Value("${app.proctoring.face-similarity-threshold:0.50}")
    private double similarityThreshold;

    @Value("${app.proctoring.max-face-verification-attempts:0}")
    private int maxAttempts;

    private final PreExamCheckStateRepository preExamCheckStateRepository;
    private final FaceVerificationLogRepository faceVerificationLogRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final ExaminationRepository examinationRepository;
    private final StudentRepository studentRepository;
    private final ExaminationService examinationService;
    private final StudentPhotoService studentPhotoService;
    private final AiEngineClient aiEngineClient;
    private final NotificationService notificationService;

    public FaceIdentityService(
            PreExamCheckStateRepository preExamCheckStateRepository,
            FaceVerificationLogRepository faceVerificationLogRepository,
            ExamAttemptRepository examAttemptRepository,
            ExaminationRepository examinationRepository,
            StudentRepository studentRepository,
            ExaminationService examinationService,
            StudentPhotoService studentPhotoService,
            AiEngineClient aiEngineClient,
            NotificationService notificationService
    ) {
        this.preExamCheckStateRepository = preExamCheckStateRepository;
        this.faceVerificationLogRepository = faceVerificationLogRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.examinationRepository = examinationRepository;
        this.studentRepository = studentRepository;
        this.examinationService = examinationService;
        this.studentPhotoService = studentPhotoService;
        this.aiEngineClient = aiEngineClient;
        this.notificationService = notificationService;
    }

    public boolean isFaceVerificationRequired() {
        return requireFaceVerification;
    }

    /**
     * Unlimited capture attempts are enabled (returns 0 meaning no cap).
     */
    public int getMaxAttempts() {
        return Math.max(0, maxAttempts);
    }

    public double getSimilarityThreshold() {
        return Math.max(0.0, Math.min(1.0, similarityThreshold));
    }

    /**
     * Verifies the live camera capture against the authenticated student's official uploaded photograph.
     * NEVER accepts a frontend-supplied roll number or reference photo identifier.
     * Does NOT store raw live photographs unnecessarily.
     * NEVER exposes similarity scores or raw embeddings in the returned student response.
     */
    @Transactional(noRollbackFor = {BadRequestException.class, ConflictException.class})
    public Map<String, Object> checkLiveFrameQuality(byte[] liveBytes, String filename) {
        if (liveBytes == null || liveBytes.length == 0) {
            return Map.of("ready", false, "status", "UNREADABLE", "message", "Camera frame is empty.");
        }
        return aiEngineClient.checkFaceFrameQuality(liveBytes, filename);
    }

    public Map<String, Object> verifyLiveFace(Long examinationId, MultipartFile liveCapture) {
        // Always derive identity from the authenticated principal
        Long studentId = SecurityUtils.resolveAuthorizedStudentId(null);
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        Examination exam = examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));

        examinationService.reconcileStatusIfNeeded(exam);
        examinationService.assertStudentEligible(examinationId, studentId);

        if (examAttemptRepository.existsByExaminationIdAndStudentIdAndStatusIn(examinationId, studentId, FINALIZED_STATUSES)) {
            throw new ConflictException("You have already completed and submitted this examination.");
        }
        LocalDateTime now = LocalDateTime.now();
        if (exam.getStatus() == ExamStatus.COMPLETED || exam.getStatus() == ExamStatus.CLOSED || exam.getStatus() == ExamStatus.EXPIRED
                || (exam.getEndTime() != null && !now.isBefore(exam.getEndTime()))) {
            throw new BadRequestException("Examination deadline has passed. Identity verification is closed.");
        }

        PreExamCheckState state = preExamCheckStateRepository.findByStudentIdAndExaminationId(studentId, examinationId)
                .orElseThrow(() -> new BadRequestException("Please complete all four verification steps and agree to instructions first."));

        if (Boolean.TRUE.equals(exam.getRequireIdVerification()) && !Boolean.TRUE.equals(state.getOtpVerified())) {
            throw new BadRequestException("Complete Step 1 (Email OTP verification) first.");
        }
        if (Boolean.TRUE.equals(exam.getRequireCamera()) && !Boolean.TRUE.equals(state.getCameraVerified())) {
            throw new BadRequestException("Complete Step 2 (Camera test) first.");
        }
        if (Boolean.TRUE.equals(exam.getRequireMicrophone()) && !Boolean.TRUE.equals(state.getMicVerified())) {
            throw new BadRequestException("Complete Step 3 (Microphone test) first.");
        }
        if (Boolean.TRUE.equals(exam.getRequireScreenShare()) && !Boolean.TRUE.equals(state.getScreenShareVerified())) {
            throw new BadRequestException("Complete Step 4 (Screen sharing) first.");
        }
        if (!Boolean.TRUE.equals(state.getInstructionsAgreed())) {
            throw new BadRequestException("Complete Step 5 (read instructions and click 'OK, I Agree') before face identity verification.");
        }

        Optional<StudentPhotoService.LoadedPhoto> officialOpt = studentPhotoService.loadOfficialPhotoForStudentInternal(studentId);

        // If already verified (AI-verified or officer-approved), verify binding to the CURRENT reference photo hash!
        if (Boolean.TRUE.equals(state.getFaceVerified())) {
            boolean isOfficerOverride = "OFFICER_APPROVED".equalsIgnoreCase(state.getFaceVerificationStatus());
            boolean hashStillMatches = isOfficerOverride
                    || (officialOpt.isPresent()
                        && state.getFaceVerifiedPhotoHash() != null
                        && state.getFaceVerifiedPhotoHash().equals(officialOpt.get().sha256Hash()));
            if (hashStillMatches) {
                return buildStudentSafeResponse(state, MSG_SUCCESS, true);
            }
            // Reference photo was removed or replaced -> invalidate stale verification and require a fresh match!
            state.setFaceVerified(false);
            state.setFaceVerifiedAt(null);
            state.setFaceVerifiedPhotoId(null);
            state.setFaceVerifiedPhotoHash(null);
            state.setFaceVerificationStatus("REVERIFY_REQUIRED");
            preExamCheckStateRepository.save(state);
        }

        // Unlimited photo capture attempts: NEVER lock out or reject the student based on retry count.
        int currentAttempts = state.getFaceVerificationAttempts() != null ? state.getFaceVerificationAttempts() : 0;

        if (liveCapture == null || liveCapture.isEmpty()) {
            throw new BadRequestException("A live camera photograph is required for identity verification.");
        }

        if (officialOpt.isEmpty()) {
            int nextAttempt = currentAttempts + 1;
            state.setFaceVerificationAttempts(nextAttempt);
            state.setFaceVerificationStatus("NO_OFFICIAL_PHOTO");
            state.setFaceVerificationMessage(MSG_NO_PHOTO);
            preExamCheckStateRepository.save(state);

            log.warn("Face verification stopped: studentId={} roll={} examId={} outcome=NO_OFFICIAL_PHOTO",
                    studentId, student.getStudentCode(), examinationId);
            recordLog(student, exam, nextAttempt, "NO_OFFICIAL_PHOTO", null, getSimilarityThreshold(), null, 0, MSG_NO_PHOTO);
            notifyOfficerUnresolved(student, exam, "missing official passport-size photograph");
            return buildStudentSafeResponse(state, MSG_NO_PHOTO, false);
        }

        byte[] liveBytes;
        try {
            liveBytes = liveCapture.getBytes();
        } catch (Exception ex) {
            throw new BadRequestException("Unable to read live camera photograph.");
        }

        StudentPhotoService.LoadedPhoto official = officialOpt.get();
        // Defense-in-depth: double-check the loaded reference photo belongs strictly to this authenticated student's roll number
        String authRoll = MasterSheetAuthorizationService.normalizeCode(student.getStudentCode());
        String refRoll = MasterSheetAuthorizationService.normalizeCode(official.studentCode());
        if (authRoll.isEmpty() || !authRoll.equals(refRoll)) {
            log.error("SECURITY: Reference photo roll mismatch! studentId={} authRoll={} refRoll={} photoId={}",
                    studentId, authRoll, refRoll, official.photoId());
            throw new BadRequestException("Reference photograph does not match authenticated student record.");
        }

        Map<String, Object> aiResult = aiEngineClient.verifyFaceIdentity(
                official.bytes(),
                official.originalFilename(),
                liveBytes,
                liveCapture.getOriginalFilename() != null ? liveCapture.getOriginalFilename() : "live_capture.jpg"
        );

        String aiStatus = String.valueOf(aiResult.getOrDefault("status", "FAILED")).toUpperCase(Locale.ROOT);
        Double similarity = aiResult.get("similarityScore") instanceof Number n ? n.doubleValue() : null;
        String engineName = aiResult.get("engine") != null ? String.valueOf(aiResult.get("engine")) : "UNKNOWN";
        Integer faceCount = aiResult.get("faceCountLive") instanceof Number n ? n.intValue() : null;
        Integer candidatesEval = aiResult.get("candidatesEvaluated") instanceof Number n ? n.intValue() : null;
        double effectiveThreshold = getSimilarityThreshold();

        // SECURITY: Only accept results from the real deep-learning embedding engine (OPENCV_SFACE_ONNX)
        // meeting the configured similarity threshold. Never approve using heuristics or missing results.
        boolean realEmbeddingEngine = "OPENCV_SFACE_ONNX".equalsIgnoreCase(engineName);
        boolean matched = realEmbeddingEngine
                && Boolean.TRUE.equals(aiResult.get("matched"))
                && "VERIFIED".equals(aiStatus)
                && similarity != null
                && similarity >= effectiveThreshold;

        int nextAttempt = currentAttempts + 1;
        state.setFaceVerificationAttempts(nextAttempt);

        String studentMessage;
        String persistedStatus;
        if (matched) {
            state.setFaceVerified(true);
            state.setFaceVerifiedAt(now);
            state.setFaceVerifiedPhotoId(official.photoId());
            state.setFaceVerifiedPhotoHash(official.sha256Hash());
            persistedStatus = "VERIFIED";
            studentMessage = MSG_SUCCESS;
        } else if (!realEmbeddingEngine && !"NO_FACE".equals(aiStatus) && !"POOR_LIGHTING".equals(aiStatus) && !"BLURRY".equals(aiStatus)) {
            state.setFaceVerified(false);
            persistedStatus = "ENGINE_UNAVAILABLE";
            studentMessage = "Face recognition service could not complete verification. Please contact the examination officer.";
        } else if ("NO_FACE".equals(aiStatus) || "BLURRY".equals(aiStatus) || "POOR_LIGHTING".equals(aiStatus)) {
            state.setFaceVerified(false);
            persistedStatus = aiStatus;
            studentMessage = MSG_NO_FACE;
        } else {
            state.setFaceVerified(false);
            persistedStatus = aiStatus;
            studentMessage = MSG_FAILED;
        }

        state.setFaceVerificationStatus(persistedStatus);
        state.setFaceVerificationMessage(studentMessage);
        preExamCheckStateRepository.save(state);

        String refHashPrefix = official.sha256Hash() != null && official.sha256Hash().length() >= 12
                ? official.sha256Hash().substring(0, 12) : "none";
        log.info("Face verification attempt: studentId={} roll={} examId={} attempt={} refPhotoId={} refHashPrefix={} engine={} score={} threshold={} candidates={} outcome={}",
                studentId, student.getStudentCode(), examinationId, nextAttempt, official.photoId(), refHashPrefix,
                engineName, similarity, effectiveThreshold, candidatesEval, persistedStatus);

        recordLog(student, exam, nextAttempt, persistedStatus, similarity, effectiveThreshold, engineName, faceCount,
                String.valueOf(aiResult.getOrDefault("message", studentMessage)));

        return buildStudentSafeResponse(state, studentMessage, matched);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listPendingReviews() {
        SecurityUtils.assertOfficerOnly();
        List<String> unresolvedStatuses = List.of(
                "OFFICER_REVIEW_REQUIRED", "FAILED", "UNCERTAIN", "NO_OFFICIAL_PHOTO", "NO_FACE", "MULTIPLE_FACES", "BLURRY", "POOR_LIGHTING", "ENGINE_UNAVAILABLE"
        );
        return preExamCheckStateRepository.findByFaceVerificationStatusesWithDetails(unresolvedStatuses).stream()
                .filter(s -> !Boolean.TRUE.equals(s.getFaceVerified()))
                .map(s -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("stateId", s.getId());
                    m.put("studentId", s.getStudent().getId());
                    m.put("studentCode", s.getStudent().getStudentCode());
                    m.put("studentName", s.getStudent().getFullName());
                    m.put("department", s.getStudent().getDepartment());
                    m.put("examinationId", s.getExamination().getId());
                    m.put("examCode", s.getExamination().getExamCode());
                    m.put("examTitle", s.getExamination().getTitle());
                    m.put("status", s.getFaceVerificationStatus());
                    m.put("attemptsUsed", s.getFaceVerificationAttempts());
                    m.put("maxAttempts", getMaxAttempts());
                    m.put("message", s.getFaceVerificationMessage());
                    m.put("hasOfficialPhoto", studentPhotoService.hasOfficialPhoto(s.getStudent().getId()));
                    m.put("updatedAt", s.getUpdatedAt());
                    return m;
                }).toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> searchAuditLogs(Long examinationId, Long studentId) {
        SecurityUtils.assertOfficerOnly();
        return faceVerificationLogRepository.searchLogs(examinationId, studentId).stream().map(l -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", l.getId());
            m.put("studentId", l.getStudent().getId());
            m.put("studentCode", l.getStudent().getStudentCode());
            m.put("studentName", l.getStudent().getFullName());
            m.put("examinationId", l.getExamination().getId());
            m.put("examCode", l.getExamination().getExamCode());
            m.put("attemptIndex", l.getAttemptIndex());
            m.put("outcome", l.getOutcome());
            m.put("similarityScore", l.getSimilarityScore());
            m.put("thresholdUsed", l.getThresholdUsed());
            m.put("engineName", l.getEngineName());
            m.put("faceCountDetected", l.getFaceCountDetected());
            m.put("message", l.getMessage());
            m.put("reviewedByAdminId", l.getReviewedByAdminId());
            m.put("reviewedAt", l.getReviewedAt());
            m.put("overrideReason", l.getOverrideReason());
            m.put("createdAt", l.getCreatedAt());
            return m;
        }).toList();
    }

    @Transactional
    public Map<String, Object> officerReview(Long stateId, boolean approve, String reason) {
        SecurityUtils.assertOfficerOnly();
        if (reason == null || reason.trim().length() < 3) {
            throw new BadRequestException("An audit reason (at least 3 characters) is required for officer identity review.");
        }
        Long adminId = SecurityUtils.getCurrentUser().map(AuthenticatedUser::adminId).orElse(null);
        PreExamCheckState state = preExamCheckStateRepository.findByIdWithDetails(stateId)
                .orElseThrow(() -> new ResourceNotFoundException("Pre-exam verification record not found: " + stateId));

        LocalDateTime now = LocalDateTime.now();
        state.setFaceVerificationReviewedByAdminId(adminId);
        state.setFaceVerificationReviewedAt(now);
        state.setFaceVerificationOverrideReason(reason.trim());

        if (approve) {
            state.setFaceVerified(true);
            state.setFaceVerifiedAt(now);
            state.setFaceVerificationStatus("OFFICER_APPROVED");
            state.setFaceVerificationMessage("Identity approved by examination officer. You may proceed with your examination.");
        } else {
            state.setFaceVerified(false);
            state.setFaceVerificationStatus("OFFICER_REJECTED");
            state.setFaceVerificationMessage("Identity verification was not approved. Please contact the examination officer.");
        }
        preExamCheckStateRepository.save(state);

        FaceVerificationLog logEntry = new FaceVerificationLog();
        logEntry.setStudent(state.getStudent());
        logEntry.setExamination(state.getExamination());
        logEntry.setAttemptIndex((state.getFaceVerificationAttempts() != null ? state.getFaceVerificationAttempts() : 0) + 1);
        logEntry.setOutcome(approve ? "OFFICER_APPROVED" : "OFFICER_REJECTED");
        logEntry.setEngineName("OFFICER_REVIEW");
        logEntry.setMessage(approve ? "Manual officer override approval" : "Manual officer rejection");
        logEntry.setReviewedByAdminId(adminId);
        logEntry.setReviewedAt(now);
        logEntry.setOverrideReason(reason.trim());
        faceVerificationLogRepository.save(logEntry);

        notificationService.send(
                RecipientType.STUDENT,
                state.getStudent(),
                "Identity Verification " + (approve ? "Approved" : "Rejected"),
                approve
                        ? "Your identity verification for " + state.getExamination().getTitle() + " has been approved by the examination officer. You may proceed."
                        : "Your identity verification for " + state.getExamination().getTitle() + " could not be approved. Please contact the examination officer.",
                NotificationCategory.VERIFICATION
        );

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("stateId", state.getId());
        resp.put("studentCode", state.getStudent().getStudentCode());
        resp.put("examinationId", state.getExamination().getId());
        resp.put("approved", approve);
        resp.put("status", state.getFaceVerificationStatus());
        resp.put("reviewedAt", now);
        return resp;
    }

    private void recordLog(
            Student student,
            Examination exam,
            int attemptIndex,
            String outcome,
            Double similarity,
            Double threshold,
            String engine,
            Integer faceCount,
            String message
    ) {
        FaceVerificationLog entry = new FaceVerificationLog();
        entry.setStudent(student);
        entry.setExamination(exam);
        entry.setAttemptIndex(attemptIndex);
        entry.setOutcome(outcome);
        entry.setSimilarityScore(similarity);
        entry.setThresholdUsed(threshold);
        entry.setEngineName(engine);
        entry.setFaceCountDetected(faceCount);
        entry.setMessage(message != null && message.length() > 500 ? message.substring(0, 500) : message);
        faceVerificationLogRepository.save(entry);
    }

    private void notifyOfficerUnresolved(Student student, Examination exam, String detail) {
        try {
            notificationService.send(
                    RecipientType.ADMIN,
                    null,
                    "Face Identity Review Needed",
                    student.getFullName() + " (" + student.getStudentCode() + ") for " + exam.getExamCode() + ": " + detail + ".",
                    NotificationCategory.VERIFICATION
            );
        } catch (Exception ignored) {
        }
    }

    /**
     * Intentionally omits similarity scores, thresholds, and raw face embeddings.
     */
    private Map<String, Object> buildStudentSafeResponse(PreExamCheckState state, String message, boolean verified) {
        int used = state.getFaceVerificationAttempts() != null ? state.getFaceVerificationAttempts() : 0;
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("verified", verified || Boolean.TRUE.equals(state.getFaceVerified()));
        resp.put("status", state.getFaceVerificationStatus() != null ? state.getFaceVerificationStatus() : (verified ? "VERIFIED" : "FAILED"));
        resp.put("message", message);
        resp.put("attemptsUsed", used);
        resp.put("maxAttempts", 0);
        resp.put("unlimitedAttempts", true);
        resp.put("attemptsRemaining", null);
        resp.put("requiresOfficerReview", false);
        return resp;
    }
}
