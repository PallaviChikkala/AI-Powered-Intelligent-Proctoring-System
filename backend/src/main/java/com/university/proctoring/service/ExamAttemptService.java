package com.university.proctoring.service;

import com.university.proctoring.dto.ExamAttemptDto;
import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.exception.ForbiddenException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.SecurityUtils;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ExamAttemptService {

    private final ExamAttemptRepository attemptRepository;
    private final ExaminationRepository examinationRepository;
    private final StudentRepository studentRepository;
    private final IdVerificationRepository idVerificationRepository;
    private final PreExamCheckStateRepository preExamCheckStateRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final QuestionRepository questionRepository;
    private final QuestionOptionRepository questionOptionRepository;
    private final StudentAnswerRepository studentAnswerRepository;
    private final ExamResultRepository examResultRepository;
    private final ScreenShareSessionRepository screenShareSessionRepository;
    private final ExaminationService examinationService;
    private final ViolationService violationService;
    private final NotificationService notificationService;
    private final SimpMessagingTemplate messagingTemplate;
    private final AiEngineClient aiEngineClient;

    public ExamAttemptService(
            ExamAttemptRepository attemptRepository,
            ExaminationRepository examinationRepository,
            StudentRepository studentRepository,
            IdVerificationRepository idVerificationRepository,
            PreExamCheckStateRepository preExamCheckStateRepository,
            ExamQuestionRepository examQuestionRepository,
            QuestionRepository questionRepository,
            QuestionOptionRepository questionOptionRepository,
            StudentAnswerRepository studentAnswerRepository,
            ExamResultRepository examResultRepository,
            ScreenShareSessionRepository screenShareSessionRepository,
            ExaminationService examinationService,
            ViolationService violationService,
            NotificationService notificationService,
            SimpMessagingTemplate messagingTemplate,
            AiEngineClient aiEngineClient
    ) {
        this.attemptRepository = attemptRepository;
        this.examinationRepository = examinationRepository;
        this.studentRepository = studentRepository;
        this.idVerificationRepository = idVerificationRepository;
        this.preExamCheckStateRepository = preExamCheckStateRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.questionRepository = questionRepository;
        this.questionOptionRepository = questionOptionRepository;
        this.studentAnswerRepository = studentAnswerRepository;
        this.examResultRepository = examResultRepository;
        this.screenShareSessionRepository = screenShareSessionRepository;
        this.examinationService = examinationService;
        this.violationService = violationService;
        this.notificationService = notificationService;
        this.messagingTemplate = messagingTemplate;
        this.aiEngineClient = aiEngineClient;
    }

    @Transactional(noRollbackFor = ConflictException.class)
    public ExamAttemptDto.AttemptSessionResponse startOrResume(ExamAttemptDto.StartRequest req) {
        Long authorizedStudentId = SecurityUtils.resolveAuthorizedStudentId(req.getStudentId());
        Examination exam = examinationRepository.findById(req.getExaminationId())
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + req.getExaminationId()));
        Student student = studentRepository.findById(authorizedStudentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + authorizedStudentId));

        examinationService.reconcileStatusIfNeeded(exam);
        if (!Boolean.TRUE.equals(student.getActive())) {
            throw new ForbiddenException("Student account is inactive and cannot enter an examination.");
        }
        examinationService.assertStudentEligible(exam.getId(), student.getId());

        LocalDateTime nowCheck = LocalDateTime.now();
        if (exam.getStatus() == ExamStatus.DRAFT) {
            throw new BadRequestException("Examination has not been published yet.");
        }
        if (exam.getStatus() == ExamStatus.SCHEDULED || exam.getStatus() == ExamStatus.PUBLISHED
                || (exam.getStartTime() != null && nowCheck.isBefore(exam.getStartTime()))) {
            throw new BadRequestException("Examination has not started yet. Scheduled start: " + exam.getStartTime());
        }
        if (exam.getStatus() == ExamStatus.COMPLETED || exam.getStatus() == ExamStatus.CLOSED || exam.getStatus() == ExamStatus.EXPIRED
                || (exam.getEndTime() != null && !nowCheck.isBefore(exam.getEndTime()))) {
            throw new BadRequestException("Examination deadline has passed. Entry is closed.");
        }
        if (exam.getStatus() != ExamStatus.ACTIVE) {
            throw new BadRequestException("Examination is not currently ongoing (status: " + exam.getStatus() + ").");
        }

        Optional<ExamAttempt> existingOpt = attemptRepository
                .findTopByExaminationIdAndStudentIdOrderByAttemptNumberDesc(exam.getId(), student.getId());

        if (existingOpt.isPresent()) {
            ExamAttempt existing = existingOpt.get();
            if (existing.getStatus() == AttemptStatus.SUBMITTED || existing.getStatus() == AttemptStatus.AUTO_SUBMITTED) {
                throw new ConflictException("You have already completed and submitted this examination.");
            }
            if (existing.getStatus() == AttemptStatus.IN_PROGRESS) {
                if (LocalDateTime.now().isAfter(existing.getExpiresAt())) {
                    finalizeAttempt(existing, AttemptStatus.AUTO_SUBMITTED, "TIME_EXPIRED");
                    throw new ConflictException("Your examination timer has expired and the attempt was auto-submitted.");
                }
                existing.setCameraActive(Boolean.TRUE.equals(req.getCameraActive()));
                existing.setMicrophoneActive(Boolean.TRUE.equals(req.getMicrophoneActive()));
                existing.setScreenShareActive(Boolean.TRUE.equals(req.getScreenShareActive()));
                existing.setLastHeartbeatAt(LocalDateTime.now());
                attemptRepository.save(existing);
                linkScreenShareSessionIfProvided(existing, req.getScreenShareSessionToken());
                messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(existing));
                return buildSessionResponse(existing);
            }
        }

        if (Boolean.TRUE.equals(exam.getRequireIdVerification())) {
            boolean otpOk = preExamCheckStateRepository
                    .findByStudentIdAndExaminationId(student.getId(), exam.getId())
                    .map(s -> Boolean.TRUE.equals(s.getOtpVerified()))
                    .orElse(false);
            if (!otpOk) {
                throw new BadRequestException("Email OTP verification must be completed before starting this examination.");
            }
        }
        if (Boolean.TRUE.equals(exam.getRequireCamera()) && !Boolean.TRUE.equals(req.getCameraActive())) {
            throw new BadRequestException("Active camera verification is mandatory before starting.");
        }
        if (Boolean.TRUE.equals(exam.getRequireMicrophone()) && !Boolean.TRUE.equals(req.getMicrophoneActive())) {
            throw new BadRequestException("Active microphone verification is mandatory before starting.");
        }
        boolean screenShareReady = Boolean.TRUE.equals(req.getScreenShareActive())
                || (req.getScreenShareSessionToken() != null && isScreenShareTokenActive(req.getScreenShareSessionToken(), student.getId(), exam.getId()));
        if (Boolean.TRUE.equals(exam.getRequireScreenShare()) && !screenShareReady) {
            throw new BadRequestException("Active screen sharing is mandatory before starting.");
        }

        LocalDateTime now = LocalDateTime.now();
        if (exam.getStartTime() != null && now.isBefore(exam.getStartTime())) {
            throw new BadRequestException("Examination has not started yet. Scheduled start: " + exam.getStartTime());
        }
        if (exam.getEndTime() != null && now.isAfter(exam.getEndTime())) {
            throw new BadRequestException("Examination window has expired. Scheduled end: " + exam.getEndTime());
        }
        LocalDateTime durationDeadline = now.plusMinutes(exam.getDurationMinutes());
        LocalDateTime expiresAt = durationDeadline.isBefore(exam.getEndTime()) ? durationDeadline : exam.getEndTime();

        ExamAttempt attempt = new ExamAttempt();
        attempt.setExamination(exam);
        attempt.setStudent(student);
        attempt.setAttemptNumber(existingOpt.map(a -> a.getAttemptNumber() + 1).orElse(1));
        attempt.setStatus(AttemptStatus.IN_PROGRESS);
        attempt.setIdVerified(true);
        attempt.setCameraActive(Boolean.TRUE.equals(req.getCameraActive()));
        attempt.setMicrophoneActive(Boolean.TRUE.equals(req.getMicrophoneActive()));
        attempt.setScreenShareActive(screenShareReady);
        attempt.setStartedAt(now);
        attempt.setExpiresAt(expiresAt);
        attempt.setLastHeartbeatAt(now);
        attempt.setClientBrowserInfo(req.getClientBrowserInfo());

        ExamAttempt saved = attemptRepository.save(attempt);
        linkScreenShareSessionIfProvided(saved, req.getScreenShareSessionToken());
        messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(saved));
        return buildSessionResponse(saved);
    }

    @Transactional
    public ExamAttemptDto.AttemptSessionResponse getSession(Long attemptId) {
        ExamAttempt attempt = findEntity(attemptId);
        SecurityUtils.resolveAuthorizedStudentId(attempt.getStudent().getId());
        Examination exam = examinationService.reconcileStatusIfNeeded(attempt.getExamination());
        LocalDateTime now = LocalDateTime.now();
        boolean pastDeadline = exam.getEndTime() != null && !now.isBefore(exam.getEndTime());
        boolean pastExpiry = attempt.getExpiresAt() != null && !now.isBefore(attempt.getExpiresAt());
        if (attempt.getStatus() == AttemptStatus.IN_PROGRESS && (pastDeadline || pastExpiry)) {
            finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, pastDeadline ? "DEADLINE_REACHED" : "TIME_EXPIRED");
        }
        return buildSessionResponse(attempt);
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public Map<String, Object> saveAnswer(Long attemptId, ExamAttemptDto.SaveAnswerRequest req) {
        ExamAttempt attempt = findEntity(attemptId);
        SecurityUtils.resolveAuthorizedStudentId(attempt.getStudent().getId());
        Examination exam = examinationService.reconcileStatusIfNeeded(attempt.getExamination());

        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new ConflictException("This examination attempt is already closed (" + attempt.getStatus() + ").");
        }
        LocalDateTime now = LocalDateTime.now();
        boolean pastDeadline = exam.getEndTime() != null && !now.isBefore(exam.getEndTime());
        boolean pastExpiry = attempt.getExpiresAt() != null && !now.isBefore(attempt.getExpiresAt());
        if (pastDeadline || pastExpiry) {
            finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, pastDeadline ? "DEADLINE_REACHED" : "TIME_EXPIRED");
            throw new BadRequestException("Examination deadline reached. Attempt has been automatically submitted.");
        }

        if (!examQuestionRepository.existsByExaminationIdAndQuestionId(attempt.getExamination().getId(), req.getQuestionId())) {
            throw new ForbiddenException("Question does not belong to the active examination.");
        }

        Question question = questionRepository.findById(req.getQuestionId())
                .orElseThrow(() -> new ResourceNotFoundException("Question not found: " + req.getQuestionId()));

        QuestionOption selectedOption = null;
        if (req.getSelectedOptionId() != null) {
            selectedOption = questionOptionRepository.findById(req.getSelectedOptionId())
                    .orElseThrow(() -> new ResourceNotFoundException("Option not found: " + req.getSelectedOptionId()));
            if (!selectedOption.getQuestion().getId().equals(question.getId())) {
                throw new BadRequestException("Selected option does not belong to the target question.");
            }
        }

        String optionIdsCsv = null;
        List<Long> validOptionIds = List.of();
        if (req.getSelectedOptionIds() != null && !req.getSelectedOptionIds().isEmpty()) {
            Set<Long> allowedOptIds = question.getOptions().stream().map(QuestionOption::getId).collect(Collectors.toSet());
            validOptionIds = req.getSelectedOptionIds().stream()
                    .filter(Objects::nonNull)
                    .filter(allowedOptIds::contains)
                    .distinct()
                    .sorted()
                    .toList();
            if (!validOptionIds.isEmpty()) {
                optionIdsCsv = validOptionIds.stream().map(String::valueOf).collect(Collectors.joining(","));
            }
        }

        StudentAnswer answer = studentAnswerRepository.findByAttemptIdAndQuestionId(attemptId, req.getQuestionId())
                .orElseGet(() -> {
                    StudentAnswer sa = new StudentAnswer();
                    sa.setAttempt(attempt);
                    sa.setQuestion(question);
                    return sa;
                });
        answer.setSelectedOption(selectedOption);
        answer.setSelectedOptionIdsCsv(optionIdsCsv);
        answer.setSubmittedTextAnswer(req.getSubmittedTextAnswer() != null ? req.getSubmittedTextAnswer().trim() : null);
        answer.setSubmittedBooleanAnswer(req.getSubmittedBooleanAnswer());
        answer.setMarkedForReview(Boolean.TRUE.equals(req.getMarkedForReview()));
        studentAnswerRepository.save(answer);

        attempt.setLastHeartbeatAt(LocalDateTime.now());
        attemptRepository.save(attempt);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("attemptId", attemptId);
        resp.put("questionId", req.getQuestionId());
        resp.put("selectedOptionId", selectedOption != null ? selectedOption.getId() : null);
        resp.put("selectedOptionIds", validOptionIds);
        resp.put("submittedTextAnswer", answer.getSubmittedTextAnswer());
        resp.put("submittedBooleanAnswer", answer.getSubmittedBooleanAnswer());
        resp.put("markedForReview", answer.getMarkedForReview());
        resp.put("savedAt", LocalDateTime.now().toString());
        resp.put("remainingSeconds", computeRemainingSeconds(attempt));
        return resp;
    }

    @Transactional
    public void updateTelemetry(Long attemptId, ExamAttemptDto.TelemetryUpdateRequest req) {
        ExamAttempt attempt = findEntity(attemptId);
        SecurityUtils.resolveAuthorizedStudentId(attempt.getStudent().getId());
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            return;
        }
        if (LocalDateTime.now().isAfter(attempt.getExpiresAt())) {
            finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, "TIME_EXPIRED");
            return;
        }
        if (req.getCameraActive() != null) attempt.setCameraActive(req.getCameraActive());
        if (req.getMicrophoneActive() != null) attempt.setMicrophoneActive(req.getMicrophoneActive());
        if (req.getScreenShareActive() != null) attempt.setScreenShareActive(req.getScreenShareActive());
        attempt.setLastHeartbeatAt(LocalDateTime.now());
        attemptRepository.save(attempt);
        messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(attempt));
    }

    @Transactional
    public ResultDto.Response submit(Long attemptId, boolean autoSubmit) {
        return submit(attemptId, autoSubmit, autoSubmit ? "TIME_EXPIRED" : "MANUAL_SUBMIT");
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public ResultDto.Response submit(Long attemptId, boolean autoSubmit, String submissionReason) {
        ExamAttempt attempt = findEntity(attemptId);
        SecurityUtils.resolveAuthorizedStudentId(attempt.getStudent().getId());
        if (attempt.getStatus() == AttemptStatus.SUBMITTED || attempt.getStatus() == AttemptStatus.AUTO_SUBMITTED) {
            ExamResult existingResult = examResultRepository.findByAttemptId(attemptId)
                    .orElseThrow(() -> new ConflictException("Attempt already submitted."));
            return toResultDto(existingResult);
        }
        Examination exam = examinationService.reconcileStatusIfNeeded(attempt.getExamination());
        LocalDateTime now = LocalDateTime.now();
        boolean pastDeadline = exam.getEndTime() != null && !now.isBefore(exam.getEndTime());
        if (!autoSubmit && pastDeadline) {
            finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, "DEADLINE_REACHED");
            throw new BadRequestException("Examination deadline has passed. Your saved answers have been automatically submitted.");
        }
        AttemptStatus targetStatus = autoSubmit ? AttemptStatus.AUTO_SUBMITTED : AttemptStatus.SUBMITTED;
        String effectiveReason = submissionReason != null ? submissionReason : (pastDeadline ? "DEADLINE_REACHED" : (autoSubmit ? "TIME_EXPIRED" : "MANUAL_SUBMIT"));
        ExamResult result = finalizeAttempt(attempt, targetStatus, effectiveReason);
        return toResultDto(result);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getStudentHistory(Long studentId) {
        studentRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + studentId));
        return attemptRepository.findByStudentIdOrderByStartedAtDesc(studentId).stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("attemptId", a.getId());
            m.put("examinationId", a.getExamination().getId());
            m.put("examCode", a.getExamination().getExamCode());
            m.put("examinationTitle", a.getExamination().getTitle());
            m.put("attemptNumber", a.getAttemptNumber());
            m.put("status", a.getStatus());
            m.put("submissionReason", a.getSubmissionReason());
            m.put("tabSwitchCount", a.getTabSwitchCount());
            m.put("screenShareInterruptionCount", a.getScreenShareInterruptionCount());
            m.put("violationCount", a.getViolationCount());
            m.put("riskLevel", a.getRiskLevel());
            m.put("startedAt", a.getStartedAt());
            m.put("submittedAt", a.getSubmittedAt());
            return m;
        }).toList();
    }

    @Scheduled(fixedDelay = 10000)
    @Transactional
    public void autoSubmitExpiredAttempts() {
        LocalDateTime now = LocalDateTime.now();
        List<ExamAttempt> expired = attemptRepository.findExpiredInProgressAttempts(now);
        for (ExamAttempt attempt : expired) {
            boolean pastDeadline = attempt.getExamination().getEndTime() != null
                    && !now.isBefore(attempt.getExamination().getEndTime());
            finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, pastDeadline ? "DEADLINE_REACHED" : "TIME_EXPIRED");
        }
    }

    @Transactional
    public int autoSubmitInProgressForExam(Long examId, String reason) {
        List<ExamAttempt> activeAttempts = attemptRepository.findInProgressByExaminationId(examId);
        for (ExamAttempt attempt : activeAttempts) {
            finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED, reason);
        }
        return activeAttempts.size();
    }

    public ExamResult finalizeAttempt(ExamAttempt attempt, AttemptStatus finalStatus, String submissionReason) {
        if (attempt.getStatus() == AttemptStatus.SUBMITTED || attempt.getStatus() == AttemptStatus.AUTO_SUBMITTED) {
            return examResultRepository.findByAttemptId(attempt.getId()).orElse(null);
        }
        LocalDateTime now = LocalDateTime.now();
        attempt.setStatus(finalStatus);
        attempt.setSubmittedAt(now);
        attempt.setSubmissionReason(submissionReason != null ? submissionReason : (finalStatus == AttemptStatus.AUTO_SUBMITTED ? "TIME_EXPIRED" : "MANUAL_SUBMIT"));
        attempt.setScreenShareActive(false);
        attemptRepository.save(attempt);

        // Close any active screen-sharing sessions linked to this attempt or student+exam
        List<ScreenShareSession> ssList = screenShareSessionRepository.findByStudentIdAndExaminationIdAndStatusIn(
                attempt.getStudent().getId(), attempt.getExamination().getId(),
                List.of(ScreenShareStatus.ACTIVE, ScreenShareStatus.INTERRUPTED)
        );
        for (ScreenShareSession ss : ssList) {
            ss.setAttempt(attempt);
            ss.setStatus(ScreenShareStatus.ENDED);
            ss.setEndedAt(now);
            screenShareSessionRepository.save(ss);
        }
        aiEngineClient.closeMonitoringSession(attempt.getId());

        List<ExamQuestion> examQuestions = examQuestionRepository.findByExaminationIdWithQuestions(attempt.getExamination().getId());
        List<StudentAnswer> answers = studentAnswerRepository.findByAttemptId(attempt.getId());
        Map<Long, StudentAnswer> answerByQuestionId = new HashMap<>();
        for (StudentAnswer sa : answers) {
            answerByQuestionId.put(sa.getQuestion().getId(), sa);
        }

        int totalQuestions = examQuestions.size();
        int answered = 0;
        int correct = 0;
        int obtainedMarks = 0;
        int computedTotalMarks = 0;

        for (ExamQuestion eq : examQuestions) {
            Question q = eq.getQuestion();
            int qMarks = eq.getMarksOverride() != null ? eq.getMarksOverride() : q.getMarks();
            computedTotalMarks += qMarks;

            StudentAnswer sa = answerByQuestionId.get(q.getId());
            if (sa == null) continue;

            QuestionType qType = q.getQuestionType() != null ? q.getQuestionType() : QuestionType.MCQ;
            switch (qType) {
                case SHORT_ANSWER, PARAGRAPH, THEORY -> {
                    if (sa.getSubmittedTextAnswer() != null && !sa.getSubmittedTextAnswer().isBlank()) {
                        answered++;
                    }
                    if (sa.getEvaluationStatus() == AnswerEvaluationStatus.MANUALLY_EVALUATED && sa.getMarksAwarded() != null) {
                        obtainedMarks += sa.getMarksAwarded();
                        if (sa.getMarksAwarded() > 0) correct++;
                    } else {
                        sa.setEvaluationStatus(AnswerEvaluationStatus.PENDING);
                        sa.setMarksAwarded(0);
                        studentAnswerRepository.save(sa);
                    }
                }
                case TRUE_FALSE -> {
                    Boolean given = sa.getSubmittedBooleanAnswer();
                    if (given == null && sa.getSelectedOption() != null) {
                        given = "true".equalsIgnoreCase(sa.getSelectedOption().getOptionText())
                                || Boolean.TRUE.equals(sa.getSelectedOption().getIsCorrect());
                    }
                    if (sa.getSubmittedBooleanAnswer() != null || sa.getSelectedOption() != null) {
                        answered++;
                        Boolean expected = q.getCorrectBooleanAnswer();
                        boolean isRight = expected != null
                                ? expected.equals(sa.getSubmittedBooleanAnswer() != null
                                    ? sa.getSubmittedBooleanAnswer()
                                    : (sa.getSelectedOption() != null && "true".equalsIgnoreCase(sa.getSelectedOption().getOptionText())))
                                : (sa.getSelectedOption() != null && Boolean.TRUE.equals(sa.getSelectedOption().getIsCorrect()));
                        sa.setEvaluationStatus(AnswerEvaluationStatus.AUTO_EVALUATED);
                        sa.setMarksAwarded(isRight ? qMarks : 0);
                        studentAnswerRepository.save(sa);
                        if (isRight) {
                            correct++;
                            obtainedMarks += qMarks;
                        }
                    }
                }
                case CHECKBOXES -> {
                    List<Long> selectedIds = parseIdCsv(sa.getSelectedOptionIdsCsv());
                    if (selectedIds.isEmpty() && sa.getSelectedOption() != null) {
                        selectedIds = List.of(sa.getSelectedOption().getId());
                    }
                    if (!selectedIds.isEmpty()) {
                        answered++;
                        List<Long> correctIds = q.getOptions().stream()
                                .filter(o -> Boolean.TRUE.equals(o.getIsCorrect()))
                                .map(QuestionOption::getId)
                                .sorted()
                                .toList();
                        boolean exactMatch = !correctIds.isEmpty() && selectedIds.equals(correctIds);
                        sa.setEvaluationStatus(AnswerEvaluationStatus.AUTO_EVALUATED);
                        sa.setMarksAwarded(exactMatch ? qMarks : 0);
                        studentAnswerRepository.save(sa);
                        if (exactMatch) {
                            correct++;
                            obtainedMarks += qMarks;
                        }
                    }
                }
                default -> {
                    if (sa.getSelectedOption() != null) {
                        answered++;
                        boolean isRight = Boolean.TRUE.equals(sa.getSelectedOption().getIsCorrect());
                        sa.setEvaluationStatus(AnswerEvaluationStatus.AUTO_EVALUATED);
                        sa.setMarksAwarded(isRight ? qMarks : 0);
                        studentAnswerRepository.save(sa);
                        if (isRight) {
                            correct++;
                            obtainedMarks += qMarks;
                        }
                    }
                }
            }
        }

        int totalMarks = computedTotalMarks > 0 ? computedTotalMarks : attempt.getExamination().getTotalMarks();
        BigDecimal percentage = calculatePercentage(obtainedMarks, totalMarks);
        boolean passed = obtainedMarks >= attempt.getExamination().getPassingMarks();

        boolean autoRelease = Boolean.TRUE.equals(attempt.getExamination().getReleaseResultsAutomatically());
        PublicationStatus pubStatus = autoRelease ? PublicationStatus.PUBLISHED : PublicationStatus.PENDING;

        ExamResult result = examResultRepository.findByAttemptId(attempt.getId()).orElseGet(ExamResult::new);
        result.setAttempt(attempt);
        result.setExamination(attempt.getExamination());
        result.setStudent(attempt.getStudent());
        result.setTotalQuestions(totalQuestions);
        result.setAnsweredQuestions(answered);
        result.setCorrectAnswers(correct);
        result.setObtainedMarks(obtainedMarks);
        result.setTotalMarks(totalMarks);
        result.setPercentage(percentage);
        result.setPassed(passed);
        result.setPublicationStatus(pubStatus);
        result.setPublishedAt(autoRelease ? now : null);
        result.setEvaluatedAt(now);

        ExamResult savedResult = examResultRepository.save(result);
        messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(attempt));
        notificationService.send(
                RecipientType.STUDENT,
                attempt.getStudent(),
                "Examination Submitted: " + attempt.getExamination().getTitle(),
                "Your attempt has been " + (finalStatus == AttemptStatus.AUTO_SUBMITTED ? "automatically submitted (" + attempt.getSubmissionReason() + ")" : "submitted")
                        + (autoRelease ? ". Score: " + obtainedMarks + "/" + totalMarks + " (" + percentage + "%)." : ". Results will be visible once published by your placement officer."),
                NotificationCategory.RESULT
        );
        return savedResult;
    }

    private void linkScreenShareSessionIfProvided(ExamAttempt attempt, String sessionToken) {
        if (sessionToken != null && !sessionToken.isBlank()) {
            screenShareSessionRepository.findBySessionToken(sessionToken).ifPresent(ss -> {
                if (ss.getStudent().getId().equals(attempt.getStudent().getId())) {
                    ss.setAttempt(attempt);
                    screenShareSessionRepository.save(ss);
                }
            });
        }
    }

    private boolean isScreenShareTokenActive(String token, Long studentId, Long examId) {
        return screenShareSessionRepository.findBySessionToken(token)
                .map(ss -> ss.getStudent().getId().equals(studentId)
                        && ss.getExamination().getId().equals(examId)
                        && ss.getStatus() == ScreenShareStatus.ACTIVE)
                .orElse(false);
    }

    public static List<Long> parseIdCsv(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Long::parseLong)
                .distinct()
                .sorted()
                .toList();
    }

    private ExamAttempt findEntity(Long id) {
        return attemptRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Exam attempt not found: " + id));
    }

    private long computeRemainingSeconds(ExamAttempt attempt) {
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) return 0L;
        long secs = Duration.between(LocalDateTime.now(), attempt.getExpiresAt()).getSeconds();
        return Math.max(0L, secs);
    }

    private ExamAttemptDto.AttemptSessionResponse buildSessionResponse(ExamAttempt attempt) {
        Examination exam = attempt.getExamination();
        List<ExamQuestion> eqs = examQuestionRepository.findByExaminationIdWithQuestions(exam.getId());
        List<StudentAnswer> savedAnswers = studentAnswerRepository.findByAttemptId(attempt.getId());
        Map<Long, StudentAnswer> answerMap = new HashMap<>();
        for (StudentAnswer sa : savedAnswers) {
            answerMap.put(sa.getQuestion().getId(), sa);
        }

        List<ExamAttemptDto.ExamQuestionItem> qItems = new ArrayList<>();
        for (ExamQuestion eq : eqs) {
            Question q = eq.getQuestion();
            StudentAnswer sa = answerMap.get(q.getId());
            ExamAttemptDto.ExamQuestionItem item = new ExamAttemptDto.ExamQuestionItem();
            item.setQuestionId(q.getId());
            item.setQuestionOrder(eq.getQuestionOrder());
            item.setSubject(q.getSubject());
            item.setTopic(q.getTopic());
            item.setQuestionType(q.getQuestionType() != null ? q.getQuestionType().name() : QuestionType.MCQ.name());
            item.setQuestionText(q.getQuestionText());
            item.setImageUrl(QuestionService.buildPublicImageUrl(q));
            item.setImageOriginalName(q.getImageOriginalName());
            item.setAdditionalImageUrls(QuestionService.buildAdditionalImageUrls(q));
            item.setMarks(eq.getMarksOverride() != null ? eq.getMarksOverride() : q.getMarks());
            item.setSelectedOptionId(sa != null && sa.getSelectedOption() != null ? sa.getSelectedOption().getId() : null);
            item.setSelectedOptionIds(sa != null ? parseIdCsv(sa.getSelectedOptionIdsCsv()) : List.of());
            item.setSubmittedTextAnswer(sa != null ? sa.getSubmittedTextAnswer() : null);
            item.setSubmittedBooleanAnswer(sa != null ? sa.getSubmittedBooleanAnswer() : null);
            item.setMarkedForReview(sa != null && Boolean.TRUE.equals(sa.getMarkedForReview()));
            // Intentionally never populate OptionView with isCorrect!
            item.setOptions(q.getOptions().stream().map(o -> {
                ExamAttemptDto.OptionView ov = new ExamAttemptDto.OptionView();
                ov.setId(o.getId());
                ov.setOptionLabel(o.getOptionLabel());
                ov.setOptionText(o.getOptionText());
                return ov;
            }).toList());
            qItems.add(item);
        }

        ScreenShareSession latestSs = screenShareSessionRepository
                .findTopByStudentIdAndExaminationIdOrderByIdDesc(attempt.getStudent().getId(), exam.getId())
                .orElse(null);

        ExamAttemptDto.AttemptSessionResponse resp = new ExamAttemptDto.AttemptSessionResponse();
        resp.setAttemptId(attempt.getId());
        resp.setExaminationId(exam.getId());
        resp.setExamCode(exam.getExamCode());
        resp.setExamTitle(exam.getTitle());
        resp.setInstructions(exam.getInstructions());
        resp.setStudentId(attempt.getStudent().getId());
        resp.setStudentCode(attempt.getStudent().getStudentCode());
        resp.setStudentName(attempt.getStudent().getFullName());
        resp.setStatus(attempt.getStatus());
        resp.setSubmissionReason(attempt.getSubmissionReason());
        resp.setDurationMinutes(exam.getDurationMinutes());
        resp.setTotalMarks(exam.getTotalMarks());
        resp.setStartedAt(attempt.getStartedAt());
        resp.setExpiresAt(attempt.getExpiresAt());
        resp.setServerNow(LocalDateTime.now());
        resp.setRemainingSeconds(computeRemainingSeconds(attempt));
        resp.setCameraActive(attempt.getCameraActive());
        resp.setMicrophoneActive(attempt.getMicrophoneActive());
        resp.setScreenShareActive(attempt.getScreenShareActive());
        resp.setRiskLevel(attempt.getRiskLevel());
        resp.setViolationCount(attempt.getViolationCount());
        resp.setTabSwitchCount(attempt.getTabSwitchCount());
        resp.setTabSwitchPolicy(exam.getTabSwitchPolicy());
        resp.setMaxTabSwitches(exam.getMaxTabSwitches());
        resp.setRequireScreenShare(exam.getRequireScreenShare());
        resp.setBlockOnScreenShareStop(exam.getBlockOnScreenShareStop());
        resp.setScreenShareStatus(latestSs != null ? latestSs.getStatus().name()
                : (Boolean.TRUE.equals(attempt.getScreenShareActive()) ? ScreenShareStatus.ACTIVE.name() : ScreenShareStatus.NOT_STARTED.name()));
        resp.setScreenShareSessionToken(latestSs != null ? latestSs.getSessionToken() : null);
        resp.setQuestions(qItems);
        return resp;
    }

    public ResultDto.Response toResultDto(ExamResult r) {
        ResultDto.Response dto = new ResultDto.Response();
        dto.setId(r.getId());
        dto.setAttemptId(r.getAttempt().getId());
        dto.setExaminationId(r.getExamination().getId());
        dto.setExamCode(r.getExamination().getExamCode());
        dto.setExaminationTitle(r.getExamination().getTitle());
        dto.setStudentId(r.getStudent().getId());
        dto.setStudentCode(r.getStudent().getStudentCode());
        dto.setStudentName(r.getStudent().getFullName());
        dto.setDepartment(r.getStudent().getDepartment());
        dto.setBranch(r.getStudent().getBranch());
        dto.setAttemptStatus(r.getAttempt().getStatus());
        dto.setTotalQuestions(r.getTotalQuestions());
        dto.setAnsweredQuestions(r.getAnsweredQuestions());
        dto.setCorrectAnswers(r.getCorrectAnswers());
        int obtained = r.getObtainedMarks() != null ? r.getObtainedMarks() : 0;
        int total = r.getTotalMarks() != null ? r.getTotalMarks() : 0;
        dto.setObtainedMarks(obtained);
        dto.setTotalMarks(total);
        dto.setPercentage(calculatePercentage(obtained, total));
        dto.setPublicationStatus(r.getPublicationStatus());
        dto.setPublishedAt(r.getPublishedAt());
        dto.setEvaluatedAt(r.getEvaluatedAt());
        return dto;
    }

    public static BigDecimal calculatePercentage(int obtainedMarks, int totalMarks) {
        if (totalMarks <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(obtainedMarks)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(totalMarks), 2, RoundingMode.HALF_UP);
    }
}
