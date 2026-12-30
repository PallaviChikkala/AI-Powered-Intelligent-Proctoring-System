package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.AnswerEvaluationStatus;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.PublicationStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public class ResultDto {

    public static class Response {
        private Long id;
        private Long attemptId;
        private Long examinationId;
        private String examCode;
        private String examinationTitle;
        private Long studentId;
        private String studentCode;
        private String studentName;
        private String department;
        private String branch;
        private AttemptStatus attemptStatus;
        private Integer totalQuestions;
        private Integer answeredQuestions;
        private Integer correctAnswers;
        private Integer incorrectAnswers;
        private Integer unansweredQuestions;
        private Integer pendingSubjectiveCount;
        private Boolean passed;
        private String evaluationStatus;
        private Integer obtainedMarks;
        private Integer totalMarks;
        private BigDecimal percentage;
        private PublicationStatus publicationStatus;
        private LocalDateTime publishedAt;
        private LocalDateTime evaluatedAt;
        private String submissionReason;
        private LocalDateTime submittedAt;
        private Integer violationCount;
        private Integer maxWarnings;
        private String submissionSummaryMessage;
        private List<ExamAttemptDto.ViolationCountItem> violationBreakdown;
        private List<ExamAttemptDto.ViolationTimelineItem> violationTimeline;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getAttemptId() { return attemptId; }
        public void setAttemptId(Long attemptId) { this.attemptId = attemptId; }
        public Long getExaminationId() { return examinationId; }
        public void setExaminationId(Long examinationId) { this.examinationId = examinationId; }
        public String getExamCode() { return examCode; }
        public void setExamCode(String examCode) { this.examCode = examCode; }
        public String getExaminationTitle() { return examinationTitle; }
        public void setExaminationTitle(String examinationTitle) { this.examinationTitle = examinationTitle; }
        public Long getStudentId() { return studentId; }
        public void setStudentId(Long studentId) { this.studentId = studentId; }
        public String getStudentCode() { return studentCode; }
        public void setStudentCode(String studentCode) { this.studentCode = studentCode; }
        public String getStudentName() { return studentName; }
        public void setStudentName(String studentName) { this.studentName = studentName; }
        public String getDepartment() { return department; }
        public void setDepartment(String department) { this.department = department; }
        public String getBranch() { return branch; }
        public void setBranch(String branch) { this.branch = branch; }
        public AttemptStatus getAttemptStatus() { return attemptStatus; }
        public void setAttemptStatus(AttemptStatus attemptStatus) { this.attemptStatus = attemptStatus; }
        public Integer getTotalQuestions() { return totalQuestions; }
        public void setTotalQuestions(Integer totalQuestions) { this.totalQuestions = totalQuestions; }
        public Integer getAnsweredQuestions() { return answeredQuestions; }
        public void setAnsweredQuestions(Integer answeredQuestions) { this.answeredQuestions = answeredQuestions; }
        public Integer getCorrectAnswers() { return correctAnswers; }
        public void setCorrectAnswers(Integer correctAnswers) { this.correctAnswers = correctAnswers; }
        public Integer getIncorrectAnswers() { return incorrectAnswers; }
        public void setIncorrectAnswers(Integer incorrectAnswers) { this.incorrectAnswers = incorrectAnswers; }
        public Integer getUnansweredQuestions() { return unansweredQuestions; }
        public void setUnansweredQuestions(Integer unansweredQuestions) { this.unansweredQuestions = unansweredQuestions; }
        public Integer getPendingSubjectiveCount() { return pendingSubjectiveCount; }
        public void setPendingSubjectiveCount(Integer pendingSubjectiveCount) { this.pendingSubjectiveCount = pendingSubjectiveCount; }
        public Boolean getPassed() { return passed; }
        public void setPassed(Boolean passed) { this.passed = passed; }
        public String getEvaluationStatus() { return evaluationStatus; }
        public void setEvaluationStatus(String evaluationStatus) { this.evaluationStatus = evaluationStatus; }
        public Integer getObtainedMarks() { return obtainedMarks; }
        public void setObtainedMarks(Integer obtainedMarks) { this.obtainedMarks = obtainedMarks; }
        public Integer getTotalMarks() { return totalMarks; }
        public void setTotalMarks(Integer totalMarks) { this.totalMarks = totalMarks; }
        public BigDecimal getPercentage() { return percentage; }
        public void setPercentage(BigDecimal percentage) { this.percentage = percentage; }
        public PublicationStatus getPublicationStatus() { return publicationStatus; }
        public void setPublicationStatus(PublicationStatus publicationStatus) { this.publicationStatus = publicationStatus; }
        public LocalDateTime getPublishedAt() { return publishedAt; }
        public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }
        public LocalDateTime getEvaluatedAt() { return evaluatedAt; }
        public void setEvaluatedAt(LocalDateTime evaluatedAt) { this.evaluatedAt = evaluatedAt; }
        public String getSubmissionReason() { return submissionReason; }
        public void setSubmissionReason(String submissionReason) { this.submissionReason = submissionReason; }
        public LocalDateTime getSubmittedAt() { return submittedAt; }
        public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
        public Integer getViolationCount() { return violationCount; }
        public void setViolationCount(Integer violationCount) { this.violationCount = violationCount; }
        public Integer getMaxWarnings() { return maxWarnings; }
        public void setMaxWarnings(Integer maxWarnings) { this.maxWarnings = maxWarnings; }
        public String getSubmissionSummaryMessage() { return submissionSummaryMessage; }
        public void setSubmissionSummaryMessage(String submissionSummaryMessage) { this.submissionSummaryMessage = submissionSummaryMessage; }
        public List<ExamAttemptDto.ViolationCountItem> getViolationBreakdown() { return violationBreakdown; }
        public void setViolationBreakdown(List<ExamAttemptDto.ViolationCountItem> violationBreakdown) { this.violationBreakdown = violationBreakdown; }
        public List<ExamAttemptDto.ViolationTimelineItem> getViolationTimeline() { return violationTimeline; }
        public void setViolationTimeline(List<ExamAttemptDto.ViolationTimelineItem> violationTimeline) { this.violationTimeline = violationTimeline; }
    }

    public record AnswerDetailView(
        Long answerId,
        Long questionId,
        String questionText,
        String questionType,
        Integer maxMarks,
        String selectedOptionText,
        String submittedTextAnswer,
        Boolean submittedBooleanAnswer,
        String expectedAnswer,
        String markingRubric,
        Integer marksAwarded,
        AnswerEvaluationStatus evaluationStatus,
        String evaluatorRemarks
    ) {}

    public record SubjectiveGradeRequest(
        @NotNull @Min(0) Integer marksAwarded,
        String evaluatorRemarks
    ) {}

    public record OfficerStudentExamRow(
        Long studentId,
        String studentCode,
        String fullName,
        String email,
        String branch,
        BigDecimal cgpa,
        String gender,
        Boolean pwd,
        String idVerificationStatus,
        Long attemptId,
        String attendanceStatus,
        LocalDateTime startedAt,
        LocalDateTime submittedAt,
        String submissionReason,
        Integer screenShareInterruptions,
        Integer tabSwitchCount,
        Integer totalViolations,
        Integer obtainedMarks,
        Integer totalMarks,
        BigDecimal percentage,
        PublicationStatus publicationStatus,
        Integer subjectivePendingCount,
        Integer maxWarnings,
        String submissionSummaryMessage,
        List<ExamAttemptDto.ViolationCountItem> violationBreakdown,
        List<ExamAttemptDto.ViolationTimelineItem> violationTimeline
    ) {}

    public record OfficerExamReportResponse(
        Long examinationId,
        String examCode,
        String title,
        String status,
        Integer totalMarks,
        Integer passingMarks,
        Boolean releaseResultsAutomatically,
        int eligibleCount,
        int startedCount,
        int submittedCount,
        int autoSubmittedCount,
        int notAttendedCount,
        List<OfficerStudentExamRow> rows
    ) {}

    public record ReviewOptionView(
        Long id,
        String optionLabel,
        String optionText,
        List<QuestionDto.OptionContentBlock> contentBlocks,
        String imageUrl,
        boolean selectedByStudent,
        boolean isCorrect
    ) {}

    public record QuestionReviewItem(
        Long answerId,
        Integer questionNumber,
        Long questionId,
        String questionType,
        String subject,
        String topic,
        String questionText,
        String imageUrl,
        List<String> additionalImageUrls,
        String imageOriginalName,
        List<ReviewOptionView> options,
        String submittedAnswer,
        Boolean submittedBooleanAnswer,
        String correctAnswer,
        String outcomeStatus, // CORRECT | INCORRECT | UNANSWERED | MANUAL_EVALUATED | PENDING_EVALUATION | EVALUATION_UNAVAILABLE
        Integer marksAwarded,
        Integer maxMarks,
        String explanation,
        String evaluatorRemarks,
        String markingRubric,
        AnswerEvaluationStatus evaluationStatus
    ) {}

    public record StudentAnswerReviewResponse(
        Long resultId,
        Long attemptId,
        Long examinationId,
        String examCode,
        String examinationTitle,
        PublicationStatus publicationStatus,
        LocalDateTime publishedAt,
        LocalDateTime submittedAt,
        LocalDateTime evaluatedAt,
        AttemptStatus attemptStatus,
        Integer obtainedMarks,
        Integer totalMarks,
        BigDecimal percentage,
        Boolean passed,
        int totalQuestions,
        int correctCount,
        int incorrectCount,
        int unansweredCount,
        int manualOrPendingCount,
        int unavailableCount,
        List<QuestionReviewItem> questions
    ) {}

    public record EmailNotificationRow(
        Long id,
        Long studentId,
        String studentCode,
        String studentName,
        String recipientEmail,
        String status,
        Integer attempts,
        String lastError,
        LocalDateTime sentAt,
        LocalDateTime lastAttemptAt
    ) {}

    public record ExamEmailNotificationSummary(
        Long examinationId,
        int total,
        int pending,
        int sent,
        int failed,
        int queuedNow,
        List<EmailNotificationRow> rows
    ) {}

    public record DepartmentScoreBucket(
        String department,
        int range90To100,
        int range80To89,
        int range70To79,
        int range60To69,
        int below60,
        int total
    ) {}

    public record DepartmentSummary(
        String department,
        int appearedCount,
        int passedCount,
        int failedCount,
        double averagePercentage,
        int highestMarks,
        double highestPercentage,
        int lowestMarks,
        double lowestPercentage,
        double passRate
    ) {}

    public record AnalyticsResultRow(
        Long resultId,
        Long studentId,
        String studentCode,
        String studentName,
        String department,
        String branch,
        String batch,
        Integer yearOfStudy,
        Long examinationId,
        String examCode,
        String examinationTitle,
        int obtainedMarks,
        int totalMarks,
        double percentage,
        boolean passed,
        String scoreRange,
        String publicationStatus,
        String attemptStatus,
        LocalDateTime evaluatedAt
    ) {}

    public record ExamAnalyticsResponse(
        Long examinationId,
        String examCode,
        String title,
        Integer totalMarks,
        Integer passingMarks,
        int eligibleCount,
        int attemptedCount,
        int completedCount,
        int autoSubmittedCount,
        int evaluatedCount,
        int publishedCount,
        int pendingEvaluationCount,
        int unpublishedCount,
        int totalStudents,
        int passedCount,
        int failedCount,
        double averagePercentage,
        double highestPercentage,
        double lowestPercentage,
        Integer highestMarks,
        Integer lowestMarks,
        Double averageMarks,
        double passRate,
        double failRate,
        boolean normalizedAcrossExams,
        List<String> availableDepartments,
        List<String> availableBatches,
        DepartmentScoreBucket overallBucket,
        List<DepartmentScoreBucket> departmentBuckets,
        List<DepartmentSummary> departmentSummaries,
        List<AnalyticsResultRow> filteredResults
    ) {}
}
