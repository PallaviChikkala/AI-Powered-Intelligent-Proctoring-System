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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(ResultService.class);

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
    private final MasterSheetBatchRepository masterSheetBatchRepository;
    private final MasterSheetRecordRepository masterSheetRecordRepository;
    private final MasterSheetAuthorizationService masterSheetAuthorizationService;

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
            ResultEmailDispatcher resultEmailDispatcher,
            MasterSheetBatchRepository masterSheetBatchRepository,
            MasterSheetRecordRepository masterSheetRecordRepository,
            MasterSheetAuthorizationService masterSheetAuthorizationService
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
        this.masterSheetBatchRepository = masterSheetBatchRepository;
        this.masterSheetRecordRepository = masterSheetRecordRepository;
        this.masterSheetAuthorizationService = masterSheetAuthorizationService;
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
            ExamResult saved = examResultRepository.save(result);
            Optional<MasterSheetRecord> masterRecOpt =
                    resolveActiveMasterSheetRecipient(saved.getStudent(), saved.getExamination().getId(), "togglePublication");
            if (masterRecOpt.isPresent()) {
                notificationService.send(
                        RecipientType.STUDENT,
                        saved.getStudent(),
                        "Results Released: " + saved.getExamination().getTitle(),
                        "Your score for " + saved.getExamination().getExamCode() + " is now published. Sign in to review your answers.",
                        NotificationCategory.RESULT
                );
                List<Long> toDispatch = queueEmailNotificationForResult(saved, masterRecOpt.get());
                scheduleAsyncDispatch(saved.getExamination().getId(), toDispatch);
            }
            return examAttemptService.toResultDto(saved);
        }
        return examAttemptService.toResultDto(examResultRepository.save(result));
    }

    @Transactional
    public Map<String, Object> setExamResultsPublication(Long examinationId, PublicationStatus status) {
        Examination exam = examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));
        // Ensure every finalized attempt (including warning-based AUTO_SUBMITTED) has an evaluated ExamResult
        // before releasing results so none are ever silently skipped.
        LocalDateTime now = LocalDateTime.now();
        if (status == PublicationStatus.PUBLISHED) {
            List<ExamAttempt> allAttempts = examAttemptRepository.findByExaminationIdOrderByStartedAtDesc(examinationId);
            for (ExamAttempt att : allAttempts) {
                if ((att.getStatus() == AttemptStatus.SUBMITTED || att.getStatus() == AttemptStatus.AUTO_SUBMITTED)
                        && examResultRepository.findByAttemptId(att.getId()).isEmpty()) {
                    examAttemptService.evaluateAndSaveResult(att, now);
                }
            }
        }
        List<ExamResult> results = examResultRepository.findAllWithDetails(examinationId);
        if (status == PublicationStatus.PUBLISHED && results.isEmpty()) {
            throw new BadRequestException("No evaluated examination results exist to release for " + exam.getExamCode() + ".");
        }

        int newlyPublishedCount = 0;
        int alreadyPublishedCount = 0;
        List<Long> emailNotificationIdsToDispatch = new ArrayList<>();
        int skippedAlreadySentCount = 0;
        int skippedUnmatchedMasterSheetCount = 0;

        for (ExamResult r : results) {
            if (status == PublicationStatus.PUBLISHED) {
                Optional<MasterSheetRecord> masterRecOpt =
                        resolveActiveMasterSheetRecipient(r.getStudent(), examinationId, "setExamResultsPublication");
                if (r.getPublicationStatus() == PublicationStatus.PUBLISHED) {
                    alreadyPublishedCount++;
                } else {
                    r.setPublicationStatus(PublicationStatus.PUBLISHED);
                    r.setPublishedAt(now);
                    examResultRepository.save(r);
                    newlyPublishedCount++;
                    if (masterRecOpt.isPresent()) {
                        notificationService.send(
                                RecipientType.STUDENT,
                                r.getStudent(),
                                "Results Released: " + exam.getTitle(),
                                "Your score for " + exam.getExamCode() + " is now published. Sign in to review your answers.",
                                NotificationCategory.RESULT
                        );
                    }
                }
                if (isValidAttemptForEmail(r)) {
                    if (masterRecOpt.isEmpty()) {
                        skippedUnmatchedMasterSheetCount++;
                        markExistingPendingAsSkippedIfPresent(examinationId, r.getStudent(),
                                "NOT_IN_ACTIVE_MASTER_SHEET");
                    } else {
                        List<Long> queued = queueEmailNotificationForResult(r, masterRecOpt.get());
                        if (queued.isEmpty()) {
                            skippedAlreadySentCount++;
                        } else {
                            emailNotificationIdsToDispatch.addAll(queued);
                        }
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
        summary.put("skippedUnmatchedMasterSheetCount", skippedUnmatchedMasterSheetCount);
        summary.put("notificationSummary", buildEmailSummary(examinationId, emailNotificationIdsToDispatch.size()));
        return summary;
    }

    private boolean isValidAttemptForEmail(ExamResult r) {
        if (r == null || r.getAttempt() == null || r.getStudent() == null) return false;
        AttemptStatus st = r.getAttempt().getStatus();
        return st == AttemptStatus.SUBMITTED || st == AttemptStatus.AUTO_SUBMITTED;
    }

    /**
     * Verifies strictly by normalized roll number / studentCode against VALID records in the
     * currently ACTIVE Master Sheet before queueing or sending any result notification.
     * Logs roll number, reason, and exam ID whenever a student is skipped.
     */
    private Optional<MasterSheetRecord> resolveActiveMasterSheetRecipient(Student student, Long examId, String workflow) {
        String rollNumber = (student != null && student.getStudentCode() != null)
                ? student.getStudentCode().trim()
                : "";
        if (student == null || rollNumber.isEmpty()) {
            log.info("Skipping result notification (workflow={}) for examId={} rollNumber=<missing> reason=MISSING_ROLL_NUMBER",
                    workflow, examId);
            return Optional.empty();
        }
        Optional<MasterSheetRecord> masterOpt =
                masterSheetAuthorizationService.findActiveMasterSheetRecordByRollNumber(student);
        if (masterOpt.isEmpty()) {
            log.info("Skipping result notification (workflow={}) for examId={} rollNumber={} reason=NOT_IN_ACTIVE_MASTER_SHEET",
                    workflow, examId, rollNumber);
            return Optional.empty();
        }
        MasterSheetRecord masterRec = masterOpt.get();
        String registeredEmail = MasterSheetAuthorizationService.resolveAuthoritativeCollegeEmail(masterRec);
        if (registeredEmail.isEmpty()) {
            log.info("Skipping result notification (workflow={}) for examId={} rollNumber={} reason=MISSING_COLLEGE_EMAIL",
                    workflow, examId, rollNumber);
            return Optional.empty();
        }
        return Optional.of(masterRec);
    }

    private void markExistingPendingAsSkippedIfPresent(Long examId, Student student, String reasonCode) {
        if (student == null || student.getId() == null) return;
        resultEmailNotificationRepository.findByExaminationIdAndStudentId(examId, student.getId())
                .ifPresent(existing -> {
                    if ("PENDING".equalsIgnoreCase(existing.getStatus())) {
                        String roll = student.getStudentCode() != null ? student.getStudentCode().trim() : "";
                        existing.setStatus("SKIPPED");
                        existing.setLastError(reasonCode + ": Roll number '" + roll + "' is not present in the current active Master Sheet.");
                        existing.setLastAttemptAt(LocalDateTime.now());
                        resultEmailNotificationRepository.save(existing);
                    }
                });
    }

    private List<Long> queueEmailNotificationForResult(ExamResult r, MasterSheetRecord masterRec) {
        Long examId = r.getExamination().getId();
        Long studentId = r.getStudent().getId();
        String authoritativeEmail = MasterSheetAuthorizationService.resolveAuthoritativeCollegeEmail(masterRec);
        if (authoritativeEmail.isEmpty()) {
            log.info("Skipping result email queueing for examId={} rollNumber={} reason=MISSING_COLLEGE_EMAIL",
                    examId, r.getStudent().getStudentCode());
            return List.of();
        }
        Optional<ResultEmailNotification> existingOpt =
                resultEmailNotificationRepository.findByExaminationIdAndStudentId(examId, studentId);
        if (existingOpt.isPresent()) {
            ResultEmailNotification existing = existingOpt.get();
            // Prevent duplicate emails: only dispatch if still PENDING (never re-send SENT; FAILED requires explicit retry)
            if ("PENDING".equalsIgnoreCase(existing.getStatus())) {
                existing.setRecipientEmail(authoritativeEmail);
                resultEmailNotificationRepository.save(existing);
                return List.of(existing.getId());
            }
            return List.of();
        }
        ResultEmailNotification n = new ResultEmailNotification();
        n.setExamination(r.getExamination());
        n.setStudent(r.getStudent());
        n.setResult(r);
        n.setRecipientEmail(authoritativeEmail);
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
            Optional<MasterSheetRecord> masterRecOpt =
                    resolveActiveMasterSheetRecipient(n.getStudent(), examinationId, "retryFailedEmails");
            if (masterRecOpt.isEmpty()) {
                String roll = (n.getStudent() != null && n.getStudent().getStudentCode() != null)
                        ? n.getStudent().getStudentCode().trim() : "";
                n.setStatus("SKIPPED");
                n.setLastError("NOT_IN_ACTIVE_MASTER_SHEET: Roll number '" + roll + "' is not present in the current active Master Sheet.");
                n.setLastAttemptAt(LocalDateTime.now());
                resultEmailNotificationRepository.save(n);
                continue;
            }
            String registeredEmail = MasterSheetAuthorizationService.resolveAuthoritativeCollegeEmail(masterRecOpt.get());
            n.setRecipientEmail(registeredEmail);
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
            else if (!"SKIPPED".equals(st)) pending++;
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

    /**
     * Reliable, idempotent post-deadline automatic evaluation and publication.
     * - Releases results ONLY after the examination deadline has passed.
     * - Verifies objective answer key completeness before releasing anything.
     * - Leaves attempts with pending ungraded subjective answers in PENDING status.
     * - Re-running after a server restart never creates duplicate results or duplicate emails.
     */
    @Transactional
    public Map<String, Object> autoEvaluateAndPublishAfterDeadline(Long examinationId) {
        Examination exam = examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));
        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("examinationId", examinationId);

        if (exam.getEndTime() == null || now.isBefore(exam.getEndTime())) {
            out.put("skipped", true);
            out.put("reason", "DEADLINE_NOT_REACHED");
            return out;
        }

        // Verify complete objective answer key before releasing results
        List<ExamQuestion> examQuestions = examQuestionRepository.findByExaminationIdWithQuestions(examinationId);
        if (examQuestions.isEmpty()) {
            out.put("skipped", true);
            out.put("reason", "NO_QUESTIONS");
            return out;
        }
        for (ExamQuestion eq : examQuestions) {
            Question q = eq.getQuestion();
            QuestionType qt = q.getQuestionType() != null ? q.getQuestionType() : QuestionType.MCQ;
            if (qt == QuestionType.SHORT_ANSWER || qt == QuestionType.PARAGRAPH || qt == QuestionType.THEORY) {
                continue;
            }
            if (qt == QuestionType.TRUE_FALSE) {
                boolean hasBool = q.getCorrectBooleanAnswer() != null;
                boolean hasOpt = q.getOptions() != null && q.getOptions().stream().anyMatch(o -> Boolean.TRUE.equals(o.getIsCorrect()));
                if (!hasBool && !hasOpt) {
                    out.put("skipped", true);
                    out.put("reason", "INCOMPLETE_ANSWER_KEY_Q" + q.getId());
                    return out;
                }
            } else {
                boolean hasCorrectOpt = q.getOptions() != null && q.getOptions().stream().anyMatch(o -> Boolean.TRUE.equals(o.getIsCorrect()));
                if (!hasCorrectOpt) {
                    out.put("skipped", true);
                    out.put("reason", "INCOMPLETE_ANSWER_KEY_Q" + q.getId());
                    return out;
                }
            }
        }

        // Ensure every finalized attempt has an evaluated ExamResult
        List<ExamAttempt> attempts = examAttemptRepository.findByExaminationIdOrderByStartedAtDesc(examinationId);
        int evaluatedCount = 0;
        int publishedCount = 0;
        int pendingSubjectiveSkipped = 0;
        List<Long> emailIdsToDispatch = new ArrayList<>();

        for (ExamAttempt att : attempts) {
            if (att.getStatus() != AttemptStatus.SUBMITTED && att.getStatus() != AttemptStatus.AUTO_SUBMITTED) {
                continue;
            }
            Optional<ExamResult> existingRes = examResultRepository.findByAttemptId(att.getId());
            ExamResult res = existingRes.orElseGet(() -> examAttemptService.evaluateAndSaveResult(att, now));
            if (existingRes.isEmpty()) evaluatedCount++;

            // Hold back attempts with non-empty ungraded subjective answers
            boolean hasPendingSubjective = studentAnswerRepository.findByAttemptId(att.getId()).stream()
                    .anyMatch(sa -> {
                        QuestionType qt = sa.getQuestion() != null && sa.getQuestion().getQuestionType() != null
                                ? sa.getQuestion().getQuestionType() : QuestionType.MCQ;
                        boolean isSubj = qt == QuestionType.SHORT_ANSWER || qt == QuestionType.PARAGRAPH || qt == QuestionType.THEORY;
                        return isSubj
                                && sa.getSubmittedTextAnswer() != null && !sa.getSubmittedTextAnswer().isBlank()
                                && sa.getEvaluationStatus() != AnswerEvaluationStatus.MANUALLY_EVALUATED;
                    });
            if (hasPendingSubjective) {
                pendingSubjectiveSkipped++;
                continue;
            }

            if (res.getPublicationStatus() != PublicationStatus.PUBLISHED) {
                res.setPublicationStatus(PublicationStatus.PUBLISHED);
                res.setPublishedAt(now);
                res.setEvaluationStatus("EVALUATED");
                examResultRepository.save(res);
                publishedCount++;
                Optional<MasterSheetRecord> masterRecOpt =
                        resolveActiveMasterSheetRecipient(res.getStudent(), examinationId, "autoEvaluateAndPublishAfterDeadline");
                if (masterRecOpt.isPresent()) {
                    notificationService.send(
                            RecipientType.STUDENT,
                            res.getStudent(),
                            "Results Released: " + exam.getTitle(),
                            "Your score for " + exam.getExamCode() + " is now available. Sign in to review your answers.",
                            NotificationCategory.RESULT
                    );
                    if (isValidAttemptForEmail(res)) {
                        emailIdsToDispatch.addAll(queueEmailNotificationForResult(res, masterRecOpt.get()));
                    }
                }
            }
        }

        if (!emailIdsToDispatch.isEmpty()) {
            scheduleAsyncDispatch(examinationId, emailIdsToDispatch);
        }

        out.put("skipped", false);
        out.put("evaluatedCount", evaluatedCount);
        out.put("publishedCount", publishedCount);
        out.put("pendingSubjectiveSkipped", pendingSubjectiveSkipped);
        out.put("queuedEmailCount", emailIdsToDispatch.size());
        return out;
    }

    private static String classifyScoreRange(double pct) {
        if (pct >= 90.0) return "90-100";
        if (pct >= 80.0) return "80-89.99";
        if (pct >= 70.0) return "70-79.99";
        if (pct >= 60.0) return "60-69.99";
        return "BELOW_60";
    }

    private static String normalizeDepartmentLabel(String branch, String department) {
        String candidate = null;
        if (branch != null && !branch.isBlank()) {
            candidate = branch.trim();
        } else if (department != null && !department.isBlank()) {
            candidate = department.trim();
        }
        if (candidate == null || candidate.isEmpty()) return null;
        String compact = candidate.replaceAll("\\s+", " ");
        if (compact.length() <= 5 && compact.matches("[A-Za-z]+")) {
            return compact.toUpperCase(Locale.ROOT);
        }
        if (compact.equalsIgnoreCase("btech") || compact.equalsIgnoreCase("b.tech")) {
            return "B.Tech";
        }
        if (compact.equalsIgnoreCase("mtech") || compact.equalsIgnoreCase("m.tech")) {
            return "M.Tech";
        }
        return compact;
    }

    private static String resolveMasterSheetDepartment(MasterSheetRecord rec) {
        if (rec == null) return null;
        return normalizeDepartmentLabel(rec.getBranch(), rec.getDepartment());
    }

    private static String resolveMasterSheetBatch(MasterSheetRecord rec) {
        if (rec == null) return null;
        if (rec.getGraduationBatch() != null && !rec.getGraduationBatch().isBlank()) {
            return rec.getGraduationBatch().trim();
        }
        if (rec.getYearOfStudy() != null) {
            return "Year " + rec.getYearOfStudy();
        }
        return null;
    }

    private static String normalizeRollKey(String code) {
        if (code == null) return "";
        return code.trim().replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    private static final String UNMAPPED_DEPT_LABEL = "Not in Active Master Sheet";

    private static String resolveBatchLabel(Student s) {
        if (s == null) return null;
        if (s.getGraduationBatch() != null && !s.getGraduationBatch().isBlank()) {
            return s.getGraduationBatch().trim();
        }
        if (s.getYearOfStudy() != null) {
            return "Year " + s.getYearOfStudy();
        }
        return null;
    }

    @Transactional(readOnly = true)
    public ResultDto.ExamAnalyticsResponse getAnalytics(
            Long examinationId,
            String department,
            String batch,
            String scoreRange
    ) {
        Examination exam = examinationId != null
                ? examinationRepository.findById(examinationId).orElse(null)
                : null;

        // Authoritative department & batch mapping strictly from the currently ACTIVE Master Sheet
        Optional<MasterSheetBatch> activeBatchOpt =
                masterSheetBatchRepository.findFirstByStatusOrderByActivatedAtDescIdDesc(BatchStatus.ACTIVE);
        Map<String, MasterSheetRecord> masterByRoll = new HashMap<>();
        Map<String, String> deptOptionsMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, String> batchOptionsMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (activeBatchOpt.isPresent()) {
            List<MasterSheetRecord> msRecords =
                    masterSheetRecordRepository.findByBatchIdOrderByRowNumberAsc(activeBatchOpt.get().getId());
            for (MasterSheetRecord rec : msRecords) {
                if (rec.getValidationStatus() != MasterSheetValidationStatus.VALID) continue;
                String rollKey = normalizeRollKey(rec.getStudentCode());
                if (!rollKey.isEmpty()) {
                    masterByRoll.putIfAbsent(rollKey, rec);
                }
                String d = resolveMasterSheetDepartment(rec);
                if (d != null) deptOptionsMap.putIfAbsent(d, d);
                String b = resolveMasterSheetBatch(rec);
                if (b != null) batchOptionsMap.putIfAbsent(b, b);
            }
        }

        List<ExamResult> rawResults = examResultRepository.findAllWithDetails(examinationId);

        // Deduplicate strictly by attemptId (keep the latest evaluated result if duplicates ever existed)
        Map<Long, ExamResult> uniqueResultByAttempt = new LinkedHashMap<>();
        for (ExamResult r : rawResults) {
            if (r.getExamination() == null) continue;
            Long attId = r.getAttempt() != null ? r.getAttempt().getId() : null;
            if (attId == null) continue;
            uniqueResultByAttempt.putIfAbsent(attId, r);
        }
        List<ExamResult> allResults = new ArrayList<>(uniqueResultByAttempt.values());

        // Fetch authoritative attempts & assignments for accurate denominators (eligible / attempted / completed / pending)
        List<ExamAttempt> rawAttempts = examinationId != null
                ? examAttemptRepository.findByExaminationIdOrderByStartedAtDesc(examinationId)
                : examAttemptRepository.findAll();
        List<ExamAssignment> rawAssignments = examinationId != null
                ? examAssignmentRepository.findByExaminationId(examinationId)
                : examAssignmentRepository.findAll();

        // Helper: resolve authoritative department from current active Master Sheet by roll number;
        // never guess or fall back to stale student department if absent from active Master Sheet.
        java.util.function.Function<Student, String> deptOf = (s) -> {
            if (s == null) return UNMAPPED_DEPT_LABEL;
            MasterSheetRecord rec = masterByRoll.get(normalizeRollKey(s.getStudentCode()));
            if (rec == null) return UNMAPPED_DEPT_LABEL;
            String d = resolveMasterSheetDepartment(rec);
            return d != null ? d : UNMAPPED_DEPT_LABEL;
        };
        java.util.function.Function<Student, String> batchOf = (s) -> {
            if (s == null) return null;
            MasterSheetRecord rec = masterByRoll.get(normalizeRollKey(s.getStudentCode()));
            if (rec != null) {
                return resolveMasterSheetBatch(rec);
            }
            return resolveBatchLabel(s);
        };

        String deptFilter = (department != null && !department.isBlank() && !"ALL".equalsIgnoreCase(department)) ? department.trim() : null;
        String batchFilter = (batch != null && !batch.isBlank() && !"ALL".equalsIgnoreCase(batch)) ? batch.trim() : null;
        String rangeFilter = (scoreRange != null && !scoreRange.isBlank() && !"ALL".equalsIgnoreCase(scoreRange)) ? scoreRange.trim() : null;

        // Eligible students matching dept + batch (unique student-exam pairs)
        Set<String> eligibleKeys = new HashSet<>();
        for (ExamAssignment ea : rawAssignments) {
            if (!Boolean.TRUE.equals(ea.getEligible())) continue;
            Student s = ea.getStudent();
            String d = deptOf.apply(s);
            String b = batchOf.apply(s);
            if (deptFilter != null && !d.equalsIgnoreCase(deptFilter)) continue;
            if (batchFilter != null && (b == null || !b.equalsIgnoreCase(batchFilter))) continue;
            Long exId = ea.getExamination() != null ? ea.getExamination().getId() : examinationId;
            if (s != null && s.getId() != null) {
                eligibleKeys.add(exId + ":" + s.getId());
            }
        }

        // Attempts matching dept + batch (strictly distinguish completed/submitted vs in-progress/pending)
        int attemptedCount = 0;
        int completedCount = 0;
        int autoSubmittedCount = 0;
        int pendingEvaluationCount = 0;
        Set<Long> seenAttemptIds = new HashSet<>();
        for (ExamAttempt att : rawAttempts) {
            if (att == null || att.getId() == null || !seenAttemptIds.add(att.getId())) continue;
            Student s = att.getStudent();
            String d = deptOf.apply(s);
            String b = batchOf.apply(s);
            if (deptFilter != null && !d.equalsIgnoreCase(deptFilter)) continue;
            if (batchFilter != null && (b == null || !b.equalsIgnoreCase(batchFilter))) continue;
            AttemptStatus st = att.getStatus();
            if (st == AttemptStatus.SUBMITTED || st == AttemptStatus.AUTO_SUBMITTED) {
                attemptedCount++;
                completedCount++;
                if (st == AttemptStatus.AUTO_SUBMITTED) autoSubmittedCount++;
                ExamResult linked = uniqueResultByAttempt.get(att.getId());
                if (linked == null || !"EVALUATED".equalsIgnoreCase(linked.getEvaluationStatus())) {
                    pendingEvaluationCount++;
                }
            } else if (st == AttemptStatus.IN_PROGRESS) {
                attemptedCount++;
            }
        }

        List<ResultDto.AnalyticsResultRow> filteredRows = new ArrayList<>();
        Map<String, List<ResultDto.AnalyticsResultRow>> byDept = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Set<Integer> distinctMaxMarks = new HashSet<>();
        int publishedCount = 0;
        int unpublishedCount = 0;

        for (ExamResult r : allResults) {
            AttemptStatus attStatus = r.getAttempt() != null ? r.getAttempt().getStatus() : null;
            // Only completed/submitted (including warning-triggered AUTO_SUBMITTED) attempts belong in score analytics
            if (attStatus != AttemptStatus.SUBMITTED && attStatus != AttemptStatus.AUTO_SUBMITTED) {
                continue;
            }
            // Exclude unevaluated/pending-score results so missing scores are never treated as 0
            if (r.getEvaluationStatus() != null && !"EVALUATED".equalsIgnoreCase(r.getEvaluationStatus())) {
                continue;
            }
            Student s = r.getStudent();
            String dept = deptOf.apply(s);
            String rowBatchRaw = batchOf.apply(s);
            String rowBatch = rowBatchRaw != null ? rowBatchRaw : "-";
            int obtained = r.getObtainedMarks() != null ? r.getObtainedMarks() : 0;
            int total = r.getTotalMarks() != null ? r.getTotalMarks() : 0;
            double pct = total > 0 ? Math.round((obtained * 10000.0) / total) / 100.0 : 0.0;
            String range = classifyScoreRange(pct);

            if (deptFilter != null && !dept.equalsIgnoreCase(deptFilter)) continue;
            if (batchFilter != null && (rowBatchRaw == null || !rowBatchRaw.equalsIgnoreCase(batchFilter))) continue;
            if (rangeFilter != null && !range.equalsIgnoreCase(rangeFilter)) continue;

            if (r.getPublicationStatus() == PublicationStatus.PUBLISHED) publishedCount++;
            else unpublishedCount++;

            if (total > 0) distinctMaxMarks.add(total);
            int passThreshold = r.getExamination().getPassingMarks() != null ? r.getExamination().getPassingMarks() : 0;
            boolean passed = r.getPassed() != null ? r.getPassed() : (obtained >= passThreshold);

            MasterSheetRecord rec = s != null ? masterByRoll.get(normalizeRollKey(s.getStudentCode())) : null;
            String officialBranch = rec != null && rec.getBranch() != null && !rec.getBranch().isBlank()
                    ? rec.getBranch().trim().toUpperCase(Locale.ROOT)
                    : dept;

            ResultDto.AnalyticsResultRow row = new ResultDto.AnalyticsResultRow(
                    r.getId(),
                    s != null ? s.getId() : null,
                    s != null ? s.getStudentCode() : "-",
                    s != null ? s.getFullName() : "-",
                    dept,
                    officialBranch,
                    rowBatch,
                    rec != null ? rec.getYearOfStudy() : (s != null ? s.getYearOfStudy() : null),
                    r.getExamination().getId(),
                    r.getExamination().getExamCode(),
                    r.getExamination().getTitle(),
                    obtained,
                    total,
                    pct,
                    passed,
                    range,
                    r.getPublicationStatus() != null ? r.getPublicationStatus().name() : "PENDING",
                    attStatus.name(),
                    r.getEvaluatedAt()
            );
            filteredRows.add(row);
            byDept.computeIfAbsent(dept, k -> new ArrayList<>()).add(row);
        }

        List<ResultDto.DepartmentScoreBucket> deptBuckets = new ArrayList<>();
        List<ResultDto.DepartmentSummary> deptSummaries = new ArrayList<>();
        int o90 = 0, o80 = 0, o70 = 0, o60 = 0, oBelow = 0;

        for (Map.Entry<String, List<ResultDto.AnalyticsResultRow>> entry : byDept.entrySet()) {
            String dept = entry.getKey();
            List<ResultDto.AnalyticsResultRow> list = entry.getValue();
            int b90 = 0, b80 = 0, b70 = 0, b60 = 0, bBelow = 0;
            int passed = 0;
            double sumPct = 0.0, hiPct = -1.0, loPct = 101.0;
            int hiMarks = Integer.MIN_VALUE, loMarks = Integer.MAX_VALUE;
            for (ResultDto.AnalyticsResultRow rr : list) {
                switch (rr.scoreRange()) {
                    case "90-100" -> b90++;
                    case "80-89.99" -> b80++;
                    case "70-79.99" -> b70++;
                    case "60-69.99" -> b60++;
                    default -> bBelow++;
                }
                if (rr.passed()) passed++;
                sumPct += rr.percentage();
                if (rr.percentage() > hiPct) hiPct = rr.percentage();
                if (rr.percentage() < loPct) loPct = rr.percentage();
                if (rr.obtainedMarks() > hiMarks) hiMarks = rr.obtainedMarks();
                if (rr.obtainedMarks() < loMarks) loMarks = rr.obtainedMarks();
            }
            o90 += b90; o80 += b80; o70 += b70; o60 += b60; oBelow += bBelow;
            int count = list.size();
            deptBuckets.add(new ResultDto.DepartmentScoreBucket(dept, b90, b80, b70, b60, bBelow, count));
            deptSummaries.add(new ResultDto.DepartmentSummary(
                    dept,
                    count,
                    passed,
                    count - passed,
                    count > 0 ? Math.round((sumPct / count) * 100.0) / 100.0 : 0.0,
                    hiMarks == Integer.MIN_VALUE ? 0 : hiMarks,
                    hiPct < 0 ? 0.0 : hiPct,
                    loMarks == Integer.MAX_VALUE ? 0 : loMarks,
                    loPct > 100 ? 0.0 : loPct,
                    count > 0 ? Math.round((passed * 10000.0) / count) / 100.0 : 0.0
            ));
        }

        int evaluatedCount = filteredRows.size();
        int totalPassed = (int) filteredRows.stream().filter(ResultDto.AnalyticsResultRow::passed).count();
        int totalFailed = evaluatedCount - totalPassed;
        double avgPct = evaluatedCount > 0
                ? Math.round((filteredRows.stream().mapToDouble(ResultDto.AnalyticsResultRow::percentage).sum() / evaluatedCount) * 100.0) / 100.0
                : 0.0;
        double hiPctAll = evaluatedCount > 0 ? filteredRows.stream().mapToDouble(ResultDto.AnalyticsResultRow::percentage).max().orElse(0.0) : 0.0;
        double loPctAll = evaluatedCount > 0 ? filteredRows.stream().mapToDouble(ResultDto.AnalyticsResultRow::percentage).min().orElse(0.0) : 0.0;
        boolean normalizedAcrossExams = distinctMaxMarks.size() > 1;
        Integer hiMarksAll = (evaluatedCount > 0 && !normalizedAcrossExams)
                ? filteredRows.stream().mapToInt(ResultDto.AnalyticsResultRow::obtainedMarks).max().orElse(0)
                : null;
        Integer loMarksAll = (evaluatedCount > 0 && !normalizedAcrossExams)
                ? filteredRows.stream().mapToInt(ResultDto.AnalyticsResultRow::obtainedMarks).min().orElse(0)
                : null;
        Double avgMarksAll = (evaluatedCount > 0 && !normalizedAcrossExams)
                ? Math.round((filteredRows.stream().mapToInt(ResultDto.AnalyticsResultRow::obtainedMarks).sum() * 100.0) / evaluatedCount) / 100.0
                : null;
        double passRateAll = evaluatedCount > 0 ? Math.round((totalPassed * 10000.0) / evaluatedCount) / 100.0 : 0.0;
        double failRateAll = evaluatedCount > 0 ? Math.round((totalFailed * 10000.0) / evaluatedCount) / 100.0 : 0.0;

        return new ResultDto.ExamAnalyticsResponse(
                exam != null ? exam.getId() : null,
                exam != null ? exam.getExamCode() : null,
                exam != null ? exam.getTitle() : "All Examinations",
                exam != null ? exam.getTotalMarks() : null,
                exam != null ? exam.getPassingMarks() : null,
                eligibleKeys.size(),
                attemptedCount,
                completedCount,
                autoSubmittedCount,
                evaluatedCount,
                publishedCount,
                pendingEvaluationCount,
                unpublishedCount,
                evaluatedCount,
                totalPassed,
                totalFailed,
                avgPct,
                hiPctAll,
                loPctAll,
                hiMarksAll,
                loMarksAll,
                avgMarksAll,
                passRateAll,
                failRateAll,
                normalizedAcrossExams,
                new ArrayList<>(deptOptionsMap.values()),
                new ArrayList<>(batchOptionsMap.values()),
                new ResultDto.DepartmentScoreBucket("OVERALL", o90, o80, o70, o60, oBelow, evaluatedCount),
                deptBuckets,
                deptSummaries,
                filteredRows
        );
    }

    private String formatFilterSummary(String department, String batch, String scoreRange) {
        List<String> parts = new ArrayList<>();
        parts.add("Dept: " + (department != null && !department.isBlank() && !"ALL".equalsIgnoreCase(department) ? department : "All"));
        parts.add("Batch: " + (batch != null && !batch.isBlank() && !"ALL".equalsIgnoreCase(batch) ? batch : "All"));
        parts.add("Range: " + (scoreRange != null && !scoreRange.isBlank() && !"ALL".equalsIgnoreCase(scoreRange) ? scoreRange : "All"));
        return String.join(" • ", parts);
    }

    @Transactional(readOnly = true)
    public byte[] exportCsv(Long examinationId) {
        String title = resolveReportTitle(examinationId);
        return ReportExportUtil.resultsToCsv(getAll(examinationId), title);
    }

    @Transactional(readOnly = true)
    public byte[] exportExcel(Long examinationId, String department, String batch, String scoreRange) {
        ResultDto.ExamAnalyticsResponse analytics = getAnalytics(examinationId, department, batch, scoreRange);
        return ReportExportUtil.analyticsToExcel(analytics, formatFilterSummary(department, batch, scoreRange));
    }

    @Transactional(readOnly = true)
    public byte[] exportPdf(Long examinationId) {
        return exportPdf(examinationId, null, null, null);
    }

    @Transactional(readOnly = true)
    public byte[] exportPdf(Long examinationId, String department, String batch, String scoreRange) {
        ResultDto.ExamAnalyticsResponse analytics = getAnalytics(examinationId, department, batch, scoreRange);
        return ReportExportUtil.analyticsToPdf(analytics, formatFilterSummary(department, batch, scoreRange));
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
