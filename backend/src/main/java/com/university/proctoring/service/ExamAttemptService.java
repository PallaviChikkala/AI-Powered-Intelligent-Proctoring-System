package com.university.proctoring.service;

import com.university.proctoring.dto.ExamAttemptDto;
import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ConflictException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.*;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class ExamAttemptService {

    private final ExamAttemptRepository attemptRepository;
    private final ExaminationRepository examinationRepository;
    private final StudentRepository studentRepository;
    private final IdVerificationRepository idVerificationRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final QuestionRepository questionRepository;
    private final QuestionOptionRepository questionOptionRepository;
    private final StudentAnswerRepository studentAnswerRepository;
    private final ExamResultRepository examResultRepository;
    private final ViolationService violationService;
    private final NotificationService notificationService;
    private final SimpMessagingTemplate messagingTemplate;

    public ExamAttemptService(
            ExamAttemptRepository attemptRepository,
            ExaminationRepository examinationRepository,
            StudentRepository studentRepository,
            IdVerificationRepository idVerificationRepository,
            ExamQuestionRepository examQuestionRepository,
            QuestionRepository questionRepository,
            QuestionOptionRepository questionOptionRepository,
            StudentAnswerRepository studentAnswerRepository,
            ExamResultRepository examResultRepository,
            ViolationService violationService,
            NotificationService notificationService,
            SimpMessagingTemplate messagingTemplate
    ) {
        this.attemptRepository = attemptRepository;
        this.examinationRepository = examinationRepository;
        this.studentRepository = studentRepository;
        this.idVerificationRepository = idVerificationRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.questionRepository = questionRepository;
        this.questionOptionRepository = questionOptionRepository;
        this.studentAnswerRepository = studentAnswerRepository;
        this.examResultRepository = examResultRepository;
        this.violationService = violationService;
        this.notificationService = notificationService;
        this.messagingTemplate = messagingTemplate;
    }

    @Transactional
    public ExamAttemptDto.AttemptSessionResponse startOrResume(ExamAttemptDto.StartRequest req) {
        Examination exam = examinationRepository.findById(req.getExaminationId())
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + req.getExaminationId()));
        Student student = studentRepository.findById(req.getStudentId())
                .orElseThrow(() -> new ResourceNotFoundException("Student not found: " + req.getStudentId()));

        if (!Boolean.TRUE.equals(student.getActive())) {
            throw new BadRequestException("Student account is inactive and cannot enter an examination.");
        }
        if (exam.getStatus() != ExamStatus.ACTIVE) {
            throw new BadRequestException("Examination is not currently active (status: " + exam.getStatus() + ").");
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
                    finalizeAttempt(existing, AttemptStatus.AUTO_SUBMITTED);
                    throw new ConflictException("Your examination timer has expired and the attempt was auto-submitted.");
                }
                existing.setCameraActive(Boolean.TRUE.equals(req.getCameraActive()));
                existing.setMicrophoneActive(Boolean.TRUE.equals(req.getMicrophoneActive()));
                existing.setScreenShareActive(Boolean.TRUE.equals(req.getScreenShareActive()));
                existing.setLastHeartbeatAt(LocalDateTime.now());
                attemptRepository.save(existing);
                messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(existing));
                return buildSessionResponse(existing);
            }
        }

        if (Boolean.TRUE.equals(exam.getRequireIdVerification())) {
            boolean dbVerified = idVerificationRepository.findTopByStudentIdOrderBySubmittedAtDesc(student.getId())
                    .map(v -> v.getStatus() == VerificationStatus.VERIFIED)
                    .orElse(false);
            if (!dbVerified) {
                throw new BadRequestException("College ID verification must be VERIFIED before starting this examination.");
            }
        }
        if (Boolean.TRUE.equals(exam.getRequireCamera()) && !Boolean.TRUE.equals(req.getCameraActive())) {
            throw new BadRequestException("Active camera verification is mandatory before starting.");
        }
        if (Boolean.TRUE.equals(exam.getRequireMicrophone()) && !Boolean.TRUE.equals(req.getMicrophoneActive())) {
            throw new BadRequestException("Active microphone verification is mandatory before starting.");
        }
        if (Boolean.TRUE.equals(exam.getRequireScreenShare()) && !Boolean.TRUE.equals(req.getScreenShareActive())) {
            throw new BadRequestException("Active entire-screen sharing is mandatory before starting.");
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
        attempt.setScreenShareActive(Boolean.TRUE.equals(req.getScreenShareActive()));
        attempt.setStartedAt(now);
        attempt.setExpiresAt(expiresAt);
        attempt.setLastHeartbeatAt(now);
        attempt.setClientBrowserInfo(req.getClientBrowserInfo());

        ExamAttempt saved = attemptRepository.save(attempt);
        messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(saved));
        return buildSessionResponse(saved);
    }

    @Transactional(readOnly = true)
    public ExamAttemptDto.AttemptSessionResponse getSession(Long attemptId) {
        ExamAttempt attempt = findEntity(attemptId);
        return buildSessionResponse(attempt);
    }

    @Transactional
    public Map<String, Object> saveAnswer(Long attemptId, ExamAttemptDto.SaveAnswerRequest req) {
        ExamAttempt attempt = findEntity(attemptId);
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new ConflictException("This examination attempt is already closed (" + attempt.getStatus() + ").");
        }
        if (LocalDateTime.now().isAfter(attempt.getExpiresAt())) {
            finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED);
            throw new BadRequestException("Examination time expired. Attempt has been automatically submitted.");
        }

        Question question = questionRepository.findById(req.getQuestionId())
                .orElseThrow(() -> new ResourceNotFoundException("Question not found: " + req.getQuestionId()));

        QuestionOption selectedOption = null;
        if (req.getSelectedOptionId() != null) {
            selectedOption = questionOptionRepository.findById(req.getSelectedOptionId())
                    .orElseThrow(() -> new ResourceNotFoundException("Option not found: " + req.getSelectedOptionId()));
        }

        StudentAnswer answer = studentAnswerRepository.findByAttemptIdAndQuestionId(attemptId, req.getQuestionId())
                .orElseGet(() -> {
                    StudentAnswer sa = new StudentAnswer();
                    sa.setAttempt(attempt);
                    sa.setQuestion(question);
                    return sa;
                });
        answer.setSelectedOption(selectedOption);
        answer.setMarkedForReview(Boolean.TRUE.equals(req.getMarkedForReview()));
        studentAnswerRepository.save(answer);

        attempt.setLastHeartbeatAt(LocalDateTime.now());
        attemptRepository.save(attempt);

        return Map.of(
                "attemptId", attemptId,
                "questionId", req.getQuestionId(),
                "selectedOptionId", selectedOption != null ? selectedOption.getId() : 0,
                "markedForReview", answer.getMarkedForReview(),
                "remainingSeconds", computeRemainingSeconds(attempt)
        );
    }

    @Transactional
    public void updateTelemetry(Long attemptId, ExamAttemptDto.TelemetryUpdateRequest req) {
        ExamAttempt attempt = findEntity(attemptId);
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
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
        ExamAttempt attempt = findEntity(attemptId);
        if (attempt.getStatus() == AttemptStatus.SUBMITTED || attempt.getStatus() == AttemptStatus.AUTO_SUBMITTED) {
            ExamResult existingResult = examResultRepository.findByAttemptId(attemptId)
                    .orElseThrow(() -> new ConflictException("Attempt already submitted."));
            return toResultDto(existingResult);
        }
        AttemptStatus targetStatus = autoSubmit ? AttemptStatus.AUTO_SUBMITTED : AttemptStatus.SUBMITTED;
        ExamResult result = finalizeAttempt(attempt, targetStatus);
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
            m.put("violationCount", a.getViolationCount());
            m.put("riskLevel", a.getRiskLevel());
            m.put("startedAt", a.getStartedAt());
            m.put("submittedAt", a.getSubmittedAt());
            return m;
        }).toList();
    }

    @Scheduled(fixedDelay = 15000)
    @Transactional
    public void autoSubmitExpiredAttempts() {
        List<ExamAttempt> expired = attemptRepository.findExpiredInProgressAttempts(LocalDateTime.now());
        for (ExamAttempt attempt : expired) {
            finalizeAttempt(attempt, AttemptStatus.AUTO_SUBMITTED);
        }
    }

    private ExamResult finalizeAttempt(ExamAttempt attempt, AttemptStatus finalStatus) {
        attempt.setStatus(finalStatus);
        attempt.setSubmittedAt(LocalDateTime.now());
        attemptRepository.save(attempt);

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
            if (sa != null && sa.getSelectedOption() != null) {
                answered++;
                if (Boolean.TRUE.equals(sa.getSelectedOption().getIsCorrect())) {
                    correct++;
                    obtainedMarks += qMarks;
                }
            }
        }

        int totalMarks = computedTotalMarks > 0 ? computedTotalMarks : attempt.getExamination().getTotalMarks();
        BigDecimal percentage = totalMarks > 0
                ? BigDecimal.valueOf(obtainedMarks * 100.0 / totalMarks).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        boolean passed = obtainedMarks >= attempt.getExamination().getPassingMarks();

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
        result.setPublicationStatus(PublicationStatus.PUBLISHED);
        result.setPublishedAt(LocalDateTime.now());
        result.setEvaluatedAt(LocalDateTime.now());

        ExamResult savedResult = examResultRepository.save(result);
        messagingTemplate.convertAndSend("/topic/monitoring", violationService.toLiveSessionView(attempt));
        notificationService.send(
                RecipientType.STUDENT,
                attempt.getStudent(),
                "Examination Submitted: " + attempt.getExamination().getTitle(),
                "Your attempt has been " + (finalStatus == AttemptStatus.AUTO_SUBMITTED ? "automatically submitted on timer expiry" : "submitted")
                        + ". Score: " + obtainedMarks + "/" + totalMarks + " (" + percentage + "%).",
                NotificationCategory.RESULT
        );
        return savedResult;
    }

    private ExamAttempt findEntity(Long id) {
        return attemptRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Exam attempt not found: " + id));
    }

    private long computeRemainingSeconds(ExamAttempt attempt) {
        long secs = Duration.between(LocalDateTime.now(), attempt.getExpiresAt()).getSeconds();
        return Math.max(0, secs);
    }

    private ExamAttemptDto.AttemptSessionResponse buildSessionResponse(ExamAttempt attempt) {
        List<ExamQuestion> eqs = examQuestionRepository.findByExaminationIdWithQuestions(attempt.getExamination().getId());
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
            item.setQuestionText(q.getQuestionText());
            item.setMarks(eq.getMarksOverride() != null ? eq.getMarksOverride() : q.getMarks());
            item.setSelectedOptionId(sa != null && sa.getSelectedOption() != null ? sa.getSelectedOption().getId() : null);
            item.setMarkedForReview(sa != null && Boolean.TRUE.equals(sa.getMarkedForReview()));
            item.setOptions(q.getOptions().stream().map(o -> {
                ExamAttemptDto.OptionView ov = new ExamAttemptDto.OptionView();
                ov.setId(o.getId());
                ov.setOptionLabel(o.getOptionLabel());
                ov.setOptionText(o.getOptionText());
                return ov;
            }).toList());
            qItems.add(item);
        }

        ExamAttemptDto.AttemptSessionResponse resp = new ExamAttemptDto.AttemptSessionResponse();
        resp.setAttemptId(attempt.getId());
        resp.setExaminationId(attempt.getExamination().getId());
        resp.setExamCode(attempt.getExamination().getExamCode());
        resp.setExamTitle(attempt.getExamination().getTitle());
        resp.setInstructions(attempt.getExamination().getInstructions());
        resp.setStudentId(attempt.getStudent().getId());
        resp.setStudentCode(attempt.getStudent().getStudentCode());
        resp.setStudentName(attempt.getStudent().getFullName());
        resp.setStatus(attempt.getStatus());
        resp.setDurationMinutes(attempt.getExamination().getDurationMinutes());
        resp.setTotalMarks(attempt.getExamination().getTotalMarks());
        resp.setStartedAt(attempt.getStartedAt());
        resp.setExpiresAt(attempt.getExpiresAt());
        resp.setServerNow(LocalDateTime.now());
        resp.setRemainingSeconds(computeRemainingSeconds(attempt));
        resp.setCameraActive(attempt.getCameraActive());
        resp.setMicrophoneActive(attempt.getMicrophoneActive());
        resp.setScreenShareActive(attempt.getScreenShareActive());
        resp.setRiskLevel(attempt.getRiskLevel());
        resp.setViolationCount(attempt.getViolationCount());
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
        dto.setObtainedMarks(r.getObtainedMarks());
        dto.setTotalMarks(r.getTotalMarks());
        dto.setPercentage(r.getPercentage());
        dto.setPassed(r.getPassed());
        dto.setPublicationStatus(r.getPublicationStatus());
        dto.setPublishedAt(r.getPublishedAt());
        dto.setEvaluatedAt(r.getEvaluatedAt());
        return dto;
    }
}
