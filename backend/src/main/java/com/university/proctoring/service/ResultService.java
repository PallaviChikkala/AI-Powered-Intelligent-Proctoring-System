package com.university.proctoring.service;

import com.university.proctoring.dto.ExamAttemptDto;
import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.SecurityUtils;
import com.university.proctoring.util.ReportExportUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class ResultService {

    private final ExamResultRepository examResultRepository;
    private final ExamAttemptService examAttemptService;
    private final ExaminationRepository examinationRepository;
    private final ExamAssignmentRepository examAssignmentRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final IdVerificationRepository idVerificationRepository;
    private final StudentAnswerRepository studentAnswerRepository;
    private final NotificationService notificationService;

    public ResultService(
            ExamResultRepository examResultRepository,
            ExamAttemptService examAttemptService,
            ExaminationRepository examinationRepository,
            ExamAssignmentRepository examAssignmentRepository,
            ExamAttemptRepository examAttemptRepository,
            IdVerificationRepository idVerificationRepository,
            StudentAnswerRepository studentAnswerRepository,
            NotificationService notificationService
    ) {
        this.examResultRepository = examResultRepository;
        this.examAttemptService = examAttemptService;
        this.examinationRepository = examinationRepository;
        this.examAssignmentRepository = examAssignmentRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.idVerificationRepository = idVerificationRepository;
        this.studentAnswerRepository = studentAnswerRepository;
        this.notificationService = notificationService;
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
        ExamResult result = examResultRepository.findById(resultId)
                .orElseThrow(() -> new ResourceNotFoundException("Result not found: " + resultId));
        result.setPublicationStatus(status);
        if (status == PublicationStatus.PUBLISHED) {
            result.setPublishedAt(LocalDateTime.now());
            notificationService.send(
                    RecipientType.STUDENT,
                    result.getStudent(),
                    "Results Released: " + result.getExamination().getTitle(),
                    "Your score for " + result.getExamination().getExamCode() + " is now published.",
                    NotificationCategory.RESULT
            );
        }
        return examAttemptService.toResultDto(examResultRepository.save(result));
    }

    @Transactional
    public int setExamResultsPublication(Long examinationId, PublicationStatus status) {
        List<ExamResult> results = examResultRepository.findAllWithDetails(examinationId);
        LocalDateTime now = LocalDateTime.now();
        for (ExamResult r : results) {
            r.setPublicationStatus(status);
            if (status == PublicationStatus.PUBLISHED) {
                r.setPublishedAt(now);
            }
            examResultRepository.save(r);
        }
        return results.size();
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
        return ReportExportUtil.resultsToCsv(getAll(examinationId));
    }

    @Transactional(readOnly = true)
    public byte[] exportPdf(Long examinationId) {
        String title = examinationId != null ? "Examination ID #" + examinationId : "All Placement Assessments";
        return ReportExportUtil.resultsToPdf(getAll(examinationId), title);
    }
}
