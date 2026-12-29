package com.university.proctoring.service;

import com.university.proctoring.dto.ExamAttemptDto;
import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ForbiddenException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.util.ReportExportUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class ResultService {

    private final ExamResultRepository examResultRepository;
    private final ExamAttemptService examAttemptService;
    private final ExaminationRepository examinationRepository;
    private final ExamQuestionRepository examQuestionRepository;
    private final ExamAssignmentRepository examAssignmentRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final IdVerificationRepository idVerificationRepository;
    private final StudentAnswerRepository studentAnswerRepository;
    private final NotificationService notificationService;
    private final ResultEmailNotificationRepository resultEmailNotificationRepository;
    private final ResultEmailDispatcher resultEmailDispatcher;

    public ResultService(
            ExamResultRepository examResultRepository,
            ExamAttemptService examAttemptService,
            ExaminationRepository examinationRepository,
            ExamQuestionRepository examQuestionRepository,
            ExamAssignmentRepository examAssignmentRepository,
            ExamAttemptRepository examAttemptRepository,
            IdVerificationRepository idVerificationRepository,
            StudentAnswerRepository studentAnswerRepository,
            NotificationService notificationService,
            ResultEmailNotificationRepository resultEmailNotificationRepository,
            ResultEmailDispatcher resultEmailDispatcher
    ) {
        this.examResultRepository = examResultRepository;
        this.examAttemptService = examAttemptService;
        this.examinationRepository = examinationRepository;
        this.examQuestionRepository = examQuestionRepository;
        this.examAssignmentRepository = examAssignmentRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.idVerificationRepository = idVerificationRepository;
        this.studentAnswerRepository = studentAnswerRepository;
        this.notificationService = notificationService;
        this.resultEmailNotificationRepository = resultEmailNotificationRepository;
        this.resultEmailDispatcher = resultEmailDispatcher;
    }

    @Transactional(readOnly = true)
    public List<ResultDto.Response> getByStudent(Long studentId) {
        Long authorizedStudentId = SecurityUtils.resolveAuthorizedStudentId(studentId);
        boolean restrictToPublished = SecurityUtils.isStudent();
        return examResultRepository.findByStudentIdWithDetails(authorizedStudentId)
                .stream()
                .filter(r -> !restrictToPublished || r.getPublicationStatus() == PublicationStatus.PUBLISHED)
                .map(examAttemptService::toResultDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ResultDto.Response> getAll(Long examinationId) {
        return examResultRepository.findAllWithDetails(examinationId)
                .stream().map(examAttemptService::toResultDto).toList();
    }

    @Transactional
    public ResultDto.Response togglePublication(Long resultId, PublicationStatus status) {
        ExamResult result = examResultRepository.findByIdWithDetails(resultId)
                .orElseThrow(() -> new ResourceNotFoundException("Result not found: " + resultId));
        boolean newlyPublished = status == PublicationStatus.PUBLISHED
                && result.getPublicationStatus() != PublicationStatus.PUBLISHED;
        result.setPublicationStatus(status);
        if (newlyPublished) {
            result.setPublishedAt(LocalDateTime.now());
            notificationService.send(
                    RecipientType.STUDENT,
                    result.getStudent(),
                    "Results Released: " + result.getExamination().getTitle(),
                    "Your score for " + result.getExamination().getExamCode() + " is now published. Sign in to review your answers.",
                    NotificationCategory.RESULT
            );
            ExamResult saved = examResultRepository.save(result);
            List<Long> toDispatch = queueEmailNotificationForResult(saved);
            scheduleAsyncDispatch(saved.getExamination().getId(), toDispatch);
            return examAttemptService.toResultDto(saved);
        }
        return examAttemptService.toResultDto(examResultRepository.save(result));
    }

    @Transactional
    public Map<String, Object> setExamResultsPublication(Long examinationId, PublicationStatus status) {
        Examination exam = examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));
        List<ExamResult> results = examResultRepository.findAllWithDetails(examinationId);
        if (status == PublicationStatus.PUBLISHED && results.isEmpty()) {
            throw new BadRequestException("No evaluated examination results exist to release for " + exam.getExamCode() + ".");
        }

        LocalDateTime now = LocalDateTime.now();
        int newlyPublishedCount = 0;
        int alreadyPublishedCount = 0;
        List<Long> emailNotificationIdsToDispatch = new ArrayList<>();
        int skippedAlreadySentCount = 0;

        for (ExamResult r : results) {
            if (status == PublicationStatus.PUBLISHED) {
                if (r.getPublicationStatus() == PublicationStatus.PUBLISHED) {
                    alreadyPublishedCount++;
                } else {
                    r.setPublicationStatus(PublicationStatus.PUBLISHED);
                    r.setPublishedAt(now);
                    examResultRepository.save(r);
                    newlyPublishedCount++;
                    notificationService.send(
                            RecipientType.STUDENT,
                            r.getStudent(),
                            "Results Released: " + exam.getTitle(),
                            "Your score for " + exam.getExamCode() + " is now published. Sign in to review your answers.",
                            NotificationCategory.RESULT
                    );
                }
                if (isValidAttemptForEmail(r)) {
                    List<Long> queued = queueEmailNotificationForResult(r);
                    if (queued.isEmpty()) {
                        skippedAlreadySentCount++;
                    } else {
                        emailNotificationIdsToDispatch.addAll(queued);
                    }
                }
            } else {
                r.setPublicationStatus(status);
                examResultRepository.save(r);
            }
        }

        if (!emailNotificationIdsToDispatch.isEmpty()) {
            scheduleAsyncDispatch(examinationId, emailNotificationIdsToDispatch);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("examinationId", examinationId);
        summary.put("status", status);
        summary.put("updatedCount", results.size());
        summary.put("publishedCount", newlyPublishedCount);
        summary.put("alreadyPublishedCount", alreadyPublishedCount);
        summary.put("queuedEmailCount", emailNotificationIdsToDispatch.size());
        summary.put("skippedEmailCount", skippedAlreadySentCount);
        summary.put("notificationSummary", buildEmailSummary(examinationId, emailNotificationIdsToDispatch.size()));
        return summary;
    }

    private boolean isValidAttemptForEmail(ExamResult r) {
        if (r == null || r.getAttempt() == null || r.getStudent() == null) return false;
        AttemptStatus st = r.getAttempt().getStatus();
        return st == AttemptStatus.SUBMITTED || st == AttemptStatus.AUTO_SUBMITTED;
    }

    private List<Long> queueEmailNotificationForResult(ExamResult r) {
        Long examId = r.getExamination().getId();
        Long studentId = r.getStudent().getId();
        Optional<ResultEmailNotification> existingOpt =
                resultEmailNotificationRepository.findByExaminationIdAndStudentId(examId, studentId);
        if (existingOpt.isPresent()) {
            ResultEmailNotification existing = existingOpt.get();
            // Prevent duplicate emails: only dispatch if still PENDING (never re-send SENT; FAILED requires explicit retry)
            if ("PENDING".equalsIgnoreCase(existing.getStatus())) {
                return List.of(existing.getId());
            }
            return List.of();
        }
        ResultEmailNotification n = new ResultEmailNotification();
        n.setExamination(r.getExamination());
        n.setStudent(r.getStudent());
        n.setResult(r);
        n.setRecipientEmail(r.getStudent().getEmail() != null ? r.getStudent().getEmail().trim() : "");
        n.setStatus("PENDING");
        n.setAttempts(0);
        ResultEmailNotification saved = resultEmailNotificationRepository.saveAndFlush(n);
        return List.of(saved.getId());
    }

    private void scheduleAsyncDispatch(Long examinationId, List<Long> notificationIds) {
        if (notificationIds == null || notificationIds.isEmpty()) return;
        List<Long> idsCopy = List.copyOf(notificationIds);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    resultEmailDispatcher.dispatchNotificationsAsync(examinationId, idsCopy);
                }
            });
        } else {
            resultEmailDispatcher.dispatchNotificationsAsync(examinationId, idsCopy);
        }
    }

    @Transactional(readOnly = true)
    public ResultDto.ExamEmailNotificationSummary getEmailNotificationSummary(Long examinationId) {
        examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));
        return buildEmailSummary(examinationId, 0);
    }

    @Transactional
    public ResultDto.ExamEmailNotificationSummary retryFailedEmails(Long examinationId) {
        examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));
        List<ResultEmailNotification> failed = resultEmailNotificationRepository
                .findByExaminationIdAndStatusIn(examinationId, List.of("FAILED"));
        List<Long> idsToRetry = new ArrayList<>();
        for (ResultEmailNotification n : failed) {
            // Refresh recipient email from student record if updated
            if (n.getStudent() != null && n.getStudent().getEmail() != null && !n.getStudent().getEmail().isBlank()) {
                n.setRecipientEmail(n.getStudent().getEmail().trim());
            }
            n.setStatus("PENDING");
            resultEmailNotificationRepository.save(n);
            idsToRetry.add(n.getId());
        }
        resultEmailNotificationRepository.flush();
        if (!idsToRetry.isEmpty()) {
            scheduleAsyncDispatch(examinationId, idsToRetry);
        }
        return buildEmailSummary(examinationId, idsToRetry.size());
    }

    private ResultDto.ExamEmailNotificationSummary buildEmailSummary(Long examinationId, int queuedNow) {
        List<ResultEmailNotification> all = resultEmailNotificationRepository.findByExaminationIdWithDetails(examinationId);
        int pending = 0;
        int sent = 0;
        int failed = 0;
        List<ResultDto.EmailNotificationRow> rows = new ArrayList<>();
        for (ResultEmailNotification n : all) {
            String st = n.getStatus() != null ? n.getStatus().toUpperCase() : "PENDING";
            if ("SENT".equals(st)) sent++;
            else if ("FAILED".equals(st)) failed++;
            else pending++;
            rows.add(new ResultDto.EmailNotificationRow(
                    n.getId(),
                    n.getStudent().getId(),
                    n.getStudent().getStudentCode(),
                    n.getStudent().getFullName(),
                    n.getRecipientEmail(),
                    st,
                    n.getAttempts(),
                    n.getLastError(),
                    n.getSentAt(),
                    n.getLastAttemptAt()
            ));
        }
        return new ResultDto.ExamEmailNotificationSummary(examinationId, all.size(), pending, sent, failed, queuedNow, rows);
    }

    @Transactional(readOnly = true)
    public ResultDto.StudentAnswerReviewResponse getStudentAnswerReview(Long resultId) {
        ExamResult result = examResultRepository.findByIdWithDetails(resultId)
                .orElseThrow(() -> new ResourceNotFoundException("Result not found: " + resultId));

        if (SecurityUtils.isStudent()) {
            // Strictly forbid accessing another student's answers or unreleased results
            SecurityUtils.resolveAuthorizedStudentId(result.getStudent().getId());
            if (result.getPublicationStatus() != PublicationStatus.PUBLISHED) {
                throw new ForbiddenException("Answer review is not available until results are officially released.");
            }
        }

        return buildAnswerReviewResponse(result.getAttempt(), result.getExamination(), result);
    }

    @Transactional(readOnly = true)
    public ResultDto.StudentAnswerReviewResponse getAttemptReviewForOfficer(Long attemptId) {
        ExamAttempt attempt = examAttemptRepository.findById(attemptId)
                .orElseThrow(() -> new ResourceNotFoundException("Attempt not found: " + attemptId));
        Examination exam = attempt.getExamination();
        ExamResult result = examResultRepository.findByAttemptId(attemptId).orElse(null);
        return buildAnswerReviewResponse(attempt, exam, result);
    }

    private ResultDto.StudentAnswerReviewResponse buildAnswerReviewResponse(
            ExamAttempt attempt,
            Examination exam,
            ExamResult result
    ) {
        List<ExamQuestion> examQuestions = examQuestionRepository.findByExaminationIdWithQuestions(exam.getId());
        List<StudentAnswer> savedAnswers = studentAnswerRepository.findByAttemptId(attempt.getId());
        Map<Long, StudentAnswer> answerByQuestionId = new HashMap<>();
        for (StudentAnswer sa : savedAnswers) {
            answerByQuestionId.put(sa.getQuestion().getId(), sa);
        }

        List<ResultDto.QuestionReviewItem> items = new ArrayList<>();
        int correctCount = 0;
        int incorrectCount = 0;
        int unansweredCount = 0;
        int manualOrPendingCount = 0;
        int unavailableCount = 0;

        int displayIndex = 0;
        for (ExamQuestion eq : examQuestions) {
            displayIndex++;
            Question q = eq.getQuestion();
            StudentAnswer sa = answerByQuestionId.get(q.getId());
            int qMarks = eq.getMarksOverride() != null ? eq.getMarksOverride() : (q.getMarks() != null ? q.getMarks() : 0);
            QuestionType qType = q.getQuestionType() != null ? q.getQuestionType() : QuestionType.MCQ;

            List<QuestionOption> sortedOptions = q.getOptions() != null ? q.getOptions().stream()
                    .sorted(Comparator.comparingInt(o -> o.getSortOrder() != null ? o.getSortOrder() : 0))
                    .toList() : List.of();

            List<Long> selectedIds = new ArrayList<>();
            if (sa != null) {
                if (sa.getSelectedOptionIdsCsv() != null && !sa.getSelectedOptionIdsCsv().isBlank()) {
                    selectedIds.addAll(ExamAttemptService.parseIdCsv(sa.getSelectedOptionIdsCsv()));
                }
                if (selectedIds.isEmpty() && sa.getSelectedOption() != null) {
                    selectedIds.add(sa.getSelectedOption().getId());
                }
            }
            Set<Long> selectedIdSet = new HashSet<>(selectedIds);

            List<ResultDto.ReviewOptionView> optionViews = sortedOptions.stream()
                    .map(o -> new ResultDto.ReviewOptionView(
                            o.getId(),
                            o.getOptionLabel(),
                            o.getOptionText(),
                            QuestionService.buildPublicOptionBlocks(q.getId(), o),
                            QuestionService.buildPublicOptionImageUrl(q.getId(), o.getImageUrl()),
                            selectedIdSet.contains(o.getId()),
                            Boolean.TRUE.equals(o.getIsCorrect())
                    ))
                    .toList();

            String submittedAnswer = null;
            String correctAnswer = null;
            String outcomeStatus;
            Integer marksAwarded = sa != null ? sa.getMarksAwarded() : 0;

            switch (qType) {
                case SHORT_ANSWER, PARAGRAPH, THEORY -> {
                    String text = sa != null ? sa.getSubmittedTextAnswer() : null;
                    boolean hasText = text != null && !text.isBlank();
                    submittedAnswer = hasText ? text : null;
                    // Never invent a correct answer for manually evaluated/descriptive questions
                    correctAnswer = null;
                    if (!hasText) {
                        outcomeStatus = "UNANSWERED";
                        unansweredCount++;
                        marksAwarded = 0;
                    } else if (sa.getEvaluationStatus() == AnswerEvaluationStatus.MANUALLY_EVALUATED) {
                        outcomeStatus = "MANUAL_EVALUATED";
                        manualOrPendingCount++;
                    } else {
                        outcomeStatus = "PENDING_EVALUATION";
                        marksAwarded = sa.getMarksAwarded();
                        manualOrPendingCount++;
                    }
                }
                case TRUE_FALSE -> {
                    Boolean expectedBool = q.getCorrectBooleanAnswer();
                    boolean hasOptionKey = sortedOptions.stream().anyMatch(o -> Boolean.TRUE.equals(o.getIsCorrect()));
                    Boolean submittedBool = sa != null ? sa.getSubmittedBooleanAnswer() : null;
                    boolean hasAnswer = submittedBool != null || (sa != null && sa.getSelectedOption() != null);

                    if (submittedBool != null) {
                        submittedAnswer = submittedBool ? "True" : "False";
                    } else if (sa != null && sa.getSelectedOption() != null) {
                        submittedAnswer = formatOptionLabel(sa.getSelectedOption());
                        submittedBool = "true".equalsIgnoreCase(sa.getSelectedOption().getOptionText());
                    }

                    if (expectedBool != null) {
                        correctAnswer = expectedBool ? "True" : "False";
                    } else if (hasOptionKey) {
                        correctAnswer = sortedOptions.stream()
                                .filter(o -> Boolean.TRUE.equals(o.getIsCorrect()))
                                .map(ResultService::formatOptionLabel)
                                .findFirst()
                                .orElse(null);
                    }

                    if (correctAnswer == null) {
                        outcomeStatus = "EVALUATION_UNAVAILABLE";
                        unavailableCount++;
                        marksAwarded = null;
                    } else if (!hasAnswer) {
                        outcomeStatus = "UNANSWERED";
                        unansweredCount++;
                        marksAwarded = 0;
                    } else {
                        boolean isRight = expectedBool != null
                                ? expectedBool.equals(submittedBool)
                                : (sa != null && sa.getSelectedOption() != null && Boolean.TRUE.equals(sa.getSelectedOption().getIsCorrect()));
                        if (isRight) {
                            outcomeStatus = "CORRECT";
                            correctCount++;
                            marksAwarded = sa != null && sa.getMarksAwarded() != null ? sa.getMarksAwarded() : qMarks;
                        } else {
                            outcomeStatus = "INCORRECT";
                            incorrectCount++;
                            marksAwarded = 0;
                        }
                    }
                }
                case CHECKBOXES -> {
                    List<Long> correctIds = sortedOptions.stream()
                            .filter(o -> Boolean.TRUE.equals(o.getIsCorrect()))
                            .map(QuestionOption::getId)
                            .sorted()
                            .toList();
                    if (!selectedIds.isEmpty()) {
                        submittedAnswer = sortedOptions.stream()
                                .filter(o -> selectedIdSet.contains(o.getId()))
                                .map(ResultService::formatOptionLabel)
                                .reduce((a, b) -> a + "; " + b)
                                .orElse(null);
                    }
                    if (!correctIds.isEmpty()) {
                        correctAnswer = sortedOptions.stream()
                                .filter(o -> Boolean.TRUE.equals(o.getIsCorrect()))
                                .map(ResultService::formatOptionLabel)
                                .reduce((a, b) -> a + "; " + b)
                                .orElse(null);
                    }

                    if (correctIds.isEmpty()) {
                        outcomeStatus = "EVALUATION_UNAVAILABLE";
                        unavailableCount++;
                        marksAwarded = null;
                    } else if (selectedIds.isEmpty()) {
                        outcomeStatus = "UNANSWERED";
                        unansweredCount++;
                        marksAwarded = 0;
                    } else {
                        List<Long> sortedSel = selectedIds.stream().distinct().sorted().toList();
                        if (sortedSel.equals(correctIds)) {
                            outcomeStatus = "CORRECT";
                            correctCount++;
                            marksAwarded = sa != null && sa.getMarksAwarded() != null ? sa.getMarksAwarded() : qMarks;
                        } else {
                            outcomeStatus = "INCORRECT";
                            incorrectCount++;
                            marksAwarded = 0;
                        }
                    }
                }
                default -> {
                    List<QuestionOption> correctOptions = sortedOptions.stream()
                            .filter(o -> Boolean.TRUE.equals(o.getIsCorrect()))
                            .toList();
                    if (sa != null && sa.getSelectedOption() != null) {
                        submittedAnswer = formatOptionLabel(sa.getSelectedOption());
                    }
                    if (!correctOptions.isEmpty()) {
                        correctAnswer = correctOptions.stream()
                                .map(ResultService::formatOptionLabel)
                                .reduce((a, b) -> a + "; " + b)
                                .orElse(null);
                    }

                    if (correctOptions.isEmpty()) {
                        outcomeStatus = "EVALUATION_UNAVAILABLE";
                        unavailableCount++;
                        marksAwarded = null;
                    } else if (sa == null || sa.getSelectedOption() == null) {
                        outcomeStatus = "UNANSWERED";
                        unansweredCount++;
                        marksAwarded = 0;
                    } else if (Boolean.TRUE.equals(sa.getSelectedOption().getIsCorrect())) {
                        outcomeStatus = "CORRECT";
                        correctCount++;
                        marksAwarded = sa.getMarksAwarded() != null ? sa.getMarksAwarded() : qMarks;
                    } else {
                        outcomeStatus = "INCORRECT";
                        incorrectCount++;
                        marksAwarded = 0;
                    }
                }
            }

            items.add(new ResultDto.QuestionReviewItem(
                    sa != null ? sa.getId() : null,
                    displayIndex,
                    q.getId(),
                    qType.name(),
                    q.getSubject(),
                    q.getTopic(),
                    q.getQuestionText(),
                    QuestionService.buildPublicImageUrl(q),
                    QuestionService.buildAdditionalImageUrls(q),
                    q.getImageOriginalName(),
                    optionViews,
                    submittedAnswer,
                    sa != null ? sa.getSubmittedBooleanAnswer() : null,
                    correctAnswer,
                    outcomeStatus,
                    marksAwarded,
                    qMarks,
                    q.getExplanation(),
                    sa != null ? sa.getEvaluatorRemarks() : null,
                    q.getMarkingRubric(),
                    sa != null ? sa.getEvaluationStatus() : null
            ));
        }

        int obtained = result != null && result.getObtainedMarks() != null
                ? result.getObtainedMarks()
                : savedAnswers.stream().mapToInt(a -> a.getMarksAwarded() != null ? a.getMarksAwarded() : 0).sum();
        int total = result != null && result.getTotalMarks() != null
                ? result.getTotalMarks()
                : (exam.getTotalMarks() != null ? exam.getTotalMarks() : 0);
        boolean passed = result != null
                ? Boolean.TRUE.equals(result.getPassed())
                : (exam.getPassingMarks() != null && obtained >= exam.getPassingMarks());
        return new ResultDto.StudentAnswerReviewResponse(
                result != null ? result.getId() : null,
                attempt.getId(),
                exam.getId(),
                exam.getExamCode(),
                exam.getTitle(),
                result != null ? result.getPublicationStatus() : PublicationStatus.PENDING,
                result != null ? result.getPublishedAt() : null,
                attempt.getSubmittedAt(),
                result != null ? result.getEvaluatedAt() : null,
                attempt.getStatus(),
                obtained,
                total,
                ExamAttemptService.calculatePercentage(obtained, total),
                passed,
                examQuestions.size(),
                correctCount,
                incorrectCount,
                unansweredCount,
                manualOrPendingCount,
                unavailableCount,
                items
        );
    }

    private static String formatOptionLabel(QuestionOption opt) {
        if (opt == null) return null;
        String label = opt.getOptionLabel() != null ? opt.getOptionLabel().trim() : "";
        String text = opt.getOptionText() != null ? opt.getOptionText().trim() : "";
        if (text.isEmpty() && opt.getImageUrl() != null && !opt.getImageUrl().isBlank()) {
            return label.isEmpty() ? "(Image option)" : label + ". (Image option)";
        }
        if (label.isEmpty()) return text;
        if (text.isEmpty()) return label;
        return label + ". " + text;
    }

    @Transactional(readOnly = true)
    public ResultDto.OfficerExamReportResponse getOfficerExamReport(Long examinationId) {
        Examination exam = examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));

        List<ExamAssignment> assignments = examAssignmentRepository.findByExaminationId(examinationId).stream()
                .filter(a -> Boolean.TRUE.equals(a.getEligible()))
                .toList();
        List<ExamAttempt> attempts = examAttemptRepository.findByExaminationIdOrderByStartedAtDesc(examinationId);
        Map<Long, ExamAttempt> attemptByStudent = new HashMap<>();
        for (ExamAttempt a : attempts) {
            attemptByStudent.putIfAbsent(a.getStudent().getId(), a);
        }
        List<ExamResult> results = examResultRepository.findAllWithDetails(examinationId);
        Map<Long, ExamResult> resultByAttempt = new HashMap<>();
        for (ExamResult r : results) {
            resultByAttempt.put(r.getAttempt().getId(), r);
        }

        Set<Long> includedStudentIds = new LinkedHashSet<>();
        List<Student> allCohort = new ArrayList<>();
        for (ExamAssignment a : assignments) {
            if (includedStudentIds.add(a.getStudent().getId())) {
                allCohort.add(a.getStudent());
            }
        }
        for (ExamAttempt a : attempts) {
            if (includedStudentIds.add(a.getStudent().getId())) {
                allCohort.add(a.getStudent());
            }
        }

        int startedCount = 0;
        int submittedCount = 0;
        int autoSubmittedCount = 0;
        int notAttendedCount = 0;

        List<ResultDto.OfficerStudentExamRow> rows = new ArrayList<>();
        for (Student s : allCohort) {
            ExamAttempt att = attemptByStudent.get(s.getId());
            ExamResult res = att != null ? resultByAttempt.get(att.getId()) : null;
            String idStatus = idVerificationRepository
                    .findTopByStudentIdAndExaminationIdOrderBySubmittedAtDesc(s.getId(), examinationId)
                    .or(() -> idVerificationRepository.findTopByStudentIdOrderBySubmittedAtDesc(s.getId()))
                    .map(v -> v.getStatus().name())
                    .orElse("NOT_SUBMITTED");

            String attendanceStatus = "NOT_ATTENDED";
            int pendingSubjective = 0;
            if (att != null) {
                startedCount++;
                attendanceStatus = att.getStatus().name();
                if (att.getStatus() == AttemptStatus.SUBMITTED) submittedCount++;
                else if (att.getStatus() == AttemptStatus.AUTO_SUBMITTED) autoSubmittedCount++;

                pendingSubjective = (int) studentAnswerRepository.findByAttemptId(att.getId()).stream()
                        .filter(sa -> sa.getEvaluationStatus() == AnswerEvaluationStatus.PENDING
                                && sa.getSubmittedTextAnswer() != null && !sa.getSubmittedTextAnswer().isBlank())
                        .count();
            } else {
                notAttendedCount++;
            }

            ExamAttemptDto.SubmissionSummary summary = (att != null && (att.getStatus() == AttemptStatus.SUBMITTED || att.getStatus() == AttemptStatus.AUTO_SUBMITTED))
                    ? examAttemptService.getOrDeriveSubmissionSummary(att)
                    : null;

            rows.add(new ResultDto.OfficerStudentExamRow(
                    s.getId(),
                    s.getStudentCode(),
                    s.getFullName(),
                    s.getEmail(),
                    s.getBranch(),
                    s.getCgpa(),
                    s.getGender(),
                    s.getPwd(),
                    idStatus,
                    att != null ? att.getId() : null,
                    attendanceStatus,
                    att != null ? att.getStartedAt() : null,
                    att != null ? att.getSubmittedAt() : null,
                    att != null ? att.getSubmissionReason() : null,
                    att != null ? att.getScreenShareInterruptionCount() : 0,
                    att != null ? att.getTabSwitchCount() : 0,
                    att != null ? att.getViolationCount() : 0,
                    res != null ? res.getObtainedMarks() : null,
                    res != null ? res.getTotalMarks() : exam.getTotalMarks(),
                    res != null ? ExamAttemptService.calculatePercentage(
                            res.getObtainedMarks() != null ? res.getObtainedMarks() : 0,
                            res.getTotalMarks() != null ? res.getTotalMarks() : 0
                    ) : null,
                    res != null ? res.getPublicationStatus() : null,
                    pendingSubjective,
                    examAttemptService.getMaxWarnings(),
                    summary != null ? summary.reasonMessage() : null,
                    summary != null ? summary.violationBreakdown() : List.of(),
                    summary != null ? summary.violationTimeline() : List.of()
            ));
        }

        return new ResultDto.OfficerExamReportResponse(
                exam.getId(),
                exam.getExamCode(),
                exam.getTitle(),
                exam.getStatus().name(),
                exam.getTotalMarks(),
                exam.getPassingMarks(),
                exam.getReleaseResultsAutomatically(),
                allCohort.size(),
                startedCount,
                submittedCount,
                autoSubmittedCount,
                notAttendedCount,
                rows
        );
    }

    @Transactional(readOnly = true)
    public List<ResultDto.AnswerDetailView> getAttemptAnswersForOfficer(Long attemptId) {
        ExamAttempt attempt = examAttemptRepository.findById(attemptId)
                .orElseThrow(() -> new ResourceNotFoundException("Attempt not found: " + attemptId));
        return studentAnswerRepository.findByAttemptId(attempt.getId()).stream().map(sa -> {
            Question q = sa.getQuestion();
            String selText = sa.getSelectedOption() != null ? sa.getSelectedOption().getOptionText() : null;
            if (sa.getSelectedOptionIdsCsv() != null && !sa.getSelectedOptionIdsCsv().isBlank()) {
                List<Long> ids = ExamAttemptService.parseIdCsv(sa.getSelectedOptionIdsCsv());
                selText = q.getOptions().stream()
                        .filter(o -> ids.contains(o.getId()))
                        .map(o -> o.getOptionLabel() + ". " + o.getOptionText())
                        .reduce((a, b) -> a + "; " + b)
                        .orElse(selText);
            }
            return new ResultDto.AnswerDetailView(
                    sa.getId(),
                    q.getId(),
                    q.getQuestionText(),
                    q.getQuestionType().name(),
                    q.getMarks(),
                    selText,
                    sa.getSubmittedTextAnswer(),
                    sa.getSubmittedBooleanAnswer(),
                    q.getExpectedAnswer(),
                    q.getMarkingRubric(),
                    sa.getMarksAwarded(),
                    sa.getEvaluationStatus(),
                    sa.getEvaluatorRemarks()
            );
        }).toList();
    }

    @Transactional
    public ResultDto.AnswerDetailView gradeSubjectiveAnswer(Long attemptId, Long answerId, ResultDto.SubjectiveGradeRequest req) {
        StudentAnswer sa = studentAnswerRepository.findById(answerId)
                .orElseThrow(() -> new ResourceNotFoundException("Answer not found: " + answerId));
        if (!sa.getAttempt().getId().equals(attemptId)) {
            throw new BadRequestException("Answer does not belong to attempt " + attemptId);
        }
        int maxMarks = sa.getQuestion().getMarks();
        if (req.marksAwarded() > maxMarks) {
            throw new BadRequestException("Awarded marks (" + req.marksAwarded() + ") cannot exceed question max marks (" + maxMarks + ").");
        }
        sa.setMarksAwarded(req.marksAwarded());
        sa.setEvaluatorRemarks(req.evaluatorRemarks());
        sa.setEvaluationStatus(AnswerEvaluationStatus.MANUALLY_EVALUATED);
        studentAnswerRepository.save(sa);

        // Recompute attempt total marks on ExamResult
        examResultRepository.findByAttemptId(attemptId).ifPresent(res -> {
            int newObtained = studentAnswerRepository.findByAttemptId(attemptId).stream()
                    .mapToInt(a -> a.getMarksAwarded() != null ? a.getMarksAwarded() : 0)
                    .sum();
            res.setObtainedMarks(newObtained);
            int total = res.getTotalMarks() != null ? res.getTotalMarks() : 0;
            res.setPercentage(ExamAttemptService.calculatePercentage(newObtained, total));
            res.setPassed(newObtained >= res.getExamination().getPassingMarks());
            res.setEvaluatedAt(LocalDateTime.now());
            examResultRepository.save(res);
        });

        Question q = sa.getQuestion();
        return new ResultDto.AnswerDetailView(
                sa.getId(), q.getId(), q.getQuestionText(), q.getQuestionType().name(), q.getMarks(),
                null, sa.getSubmittedTextAnswer(), sa.getSubmittedBooleanAnswer(), q.getExpectedAnswer(),
                q.getMarkingRubric(), sa.getMarksAwarded(), sa.getEvaluationStatus(), sa.getEvaluatorRemarks()
        );
    }

    @Transactional(readOnly = true)
    public byte[] exportCsv(Long examinationId) {
        String title = resolveReportTitle(examinationId);
        return ReportExportUtil.resultsToCsv(getAll(examinationId), title);
    }

    @Transactional(readOnly = true)
    public byte[] exportPdf(Long examinationId) {
        String title = resolveReportTitle(examinationId);
        return ReportExportUtil.resultsToPdf(getAll(examinationId), title);
    }

    @Transactional(readOnly = true)
    public String buildExportFilename(Long examinationId, String extension) {
        if (examinationId == null) {
            return "All_Examinations_Results." + extension;
        }
        return examinationRepository.findById(examinationId)
                .map(e -> {
                    String safeTitle = (e.getTitle() != null ? e.getTitle() : "Examination")
                            .trim().replaceAll("[^a-zA-Z0-9]+", "_").replaceAll("^_+|_+$", "");
                    String safeCode = (e.getExamCode() != null ? e.getExamCode() : String.valueOf(examinationId))
                            .trim().replaceAll("[^a-zA-Z0-9-]+", "_");
                    if (safeTitle.length() > 40) safeTitle = safeTitle.substring(0, 40);
                    return safeTitle + "_" + safeCode + "_Results." + extension;
                })
                .orElse("Examination_" + examinationId + "_Results." + extension);
    }

    private String resolveReportTitle(Long examinationId) {
        if (examinationId == null) return "All Placement Assessments";
        return examinationRepository.findById(examinationId)
                .map(e -> e.getTitle() + " (" + e.getExamCode() + ")")
                .orElse("Examination ID #" + examinationId);
    }
}
