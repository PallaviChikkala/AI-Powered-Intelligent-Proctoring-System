package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.ReviewStatus;
import com.university.proctoring.entity.enums.ViolationSeverity;
import com.university.proctoring.entity.enums.ViolationSource;
import com.university.proctoring.entity.enums.ViolationType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public class ViolationDto {

    public static class ReportRequest {
        private Long attemptId;
        @NotNull(message = "Student ID is required")
        private Long studentId;
        @NotNull(message = "Examination ID is required")
        private Long examinationId;
        @NotNull(message = "Violation type is required")
        private ViolationType violationType;
        private ViolationSeverity severity = ViolationSeverity.MEDIUM;
        private ViolationSource source = ViolationSource.BROWSER_TELEMETRY;
        @NotBlank(message = "Description is required")
        private String description;
        private String screenshotUrl;
        private BigDecimal confidenceScore;
        private LocalDateTime occurredAt;
        private String eventId;

        public Long getAttemptId() { return attemptId; }
        public void setAttemptId(Long attemptId) { this.attemptId = attemptId; }
        public Long getStudentId() { return studentId; }
        public void setStudentId(Long studentId) { this.studentId = studentId; }
        public Long getExaminationId() { return examinationId; }
        public void setExaminationId(Long examinationId) { this.examinationId = examinationId; }
        public ViolationType getViolationType() { return violationType; }
        public void setViolationType(ViolationType violationType) { this.violationType = violationType; }
        public ViolationSeverity getSeverity() { return severity; }
        public void setSeverity(ViolationSeverity severity) { this.severity = severity; }
        public ViolationSource getSource() { return source; }
        public void setSource(ViolationSource source) { this.source = source; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getScreenshotUrl() { return screenshotUrl; }
        public void setScreenshotUrl(String screenshotUrl) { this.screenshotUrl = screenshotUrl; }
        public BigDecimal getConfidenceScore() { return confidenceScore; }
        public void setConfidenceScore(BigDecimal confidenceScore) { this.confidenceScore = confidenceScore; }
        public LocalDateTime getOccurredAt() { return occurredAt; }
        public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
        public String getEventId() { return eventId; }
        public void setEventId(String eventId) { this.eventId = eventId; }
    }

    public static class ReviewRequest {
        @NotNull(message = "Review status is required")
        private ReviewStatus reviewStatus;
        private String reviewerRemarks;
        private Long adminId;

        public ReviewStatus getReviewStatus() { return reviewStatus; }
        public void setReviewStatus(ReviewStatus reviewStatus) { this.reviewStatus = reviewStatus; }
        public String getReviewerRemarks() { return reviewerRemarks; }
        public void setReviewerRemarks(String reviewerRemarks) { this.reviewerRemarks = reviewerRemarks; }
        public Long getAdminId() { return adminId; }
        public void setAdminId(Long adminId) { this.adminId = adminId; }
    }

    public static class Response {
        private Long id;
        private Long attemptId;
        private Long studentId;
        private String studentCode;
        private String studentName;
        private String department;
        private Long examinationId;
        private String examCode;
        private String examinationTitle;
        private ViolationType violationType;
        private ViolationSeverity severity;
        private ViolationSource source;
        private String description;
        private String screenshotUrl;
        private BigDecimal confidenceScore;
        private ReviewStatus reviewStatus;
        private String reviewerRemarks;
        private LocalDateTime occurredAt;
        private LocalDateTime reviewedAt;
        private Boolean archivedFromQueue = Boolean.FALSE;
        private LocalDateTime archivedAt;
        private LocalDateTime hiddenAt;
        private LocalDateTime returnedAt;
        private Long durationSeconds;
        private Integer incidentNumber;
        private String eventSource;
        private String metadataJson;
        private String eventId;
        private Boolean duplicate = Boolean.FALSE;
        private Integer totalWarningCount;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getAttemptId() { return attemptId; }
        public void setAttemptId(Long attemptId) { this.attemptId = attemptId; }
        public Long getStudentId() { return studentId; }
        public void setStudentId(Long studentId) { this.studentId = studentId; }
        public String getStudentCode() { return studentCode; }
        public void setStudentCode(String studentCode) { this.studentCode = studentCode; }
        public String getStudentName() { return studentName; }
        public void setStudentName(String studentName) { this.studentName = studentName; }
        public String getDepartment() { return department; }
        public void setDepartment(String department) { this.department = department; }
        public Long getExaminationId() { return examinationId; }
        public void setExaminationId(Long examinationId) { this.examinationId = examinationId; }
        public String getExamCode() { return examCode; }
        public void setExamCode(String examCode) { this.examCode = examCode; }
        public String getExaminationTitle() { return examinationTitle; }
        public void setExaminationTitle(String examinationTitle) { this.examinationTitle = examinationTitle; }
        public ViolationType getViolationType() { return violationType; }
        public void setViolationType(ViolationType violationType) { this.violationType = violationType; }
        public ViolationSeverity getSeverity() { return severity; }
        public void setSeverity(ViolationSeverity severity) { this.severity = severity; }
        public ViolationSource getSource() { return source; }
        public void setSource(ViolationSource source) { this.source = source; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getScreenshotUrl() { return screenshotUrl; }
        public void setScreenshotUrl(String screenshotUrl) { this.screenshotUrl = screenshotUrl; }
        public BigDecimal getConfidenceScore() { return confidenceScore; }
        public void setConfidenceScore(BigDecimal confidenceScore) { this.confidenceScore = confidenceScore; }
        public ReviewStatus getReviewStatus() { return reviewStatus; }
        public void setReviewStatus(ReviewStatus reviewStatus) { this.reviewStatus = reviewStatus; }
        public String getReviewerRemarks() { return reviewerRemarks; }
        public void setReviewerRemarks(String reviewerRemarks) { this.reviewerRemarks = reviewerRemarks; }
        public LocalDateTime getOccurredAt() { return occurredAt; }
        public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
        public LocalDateTime getReviewedAt() { return reviewedAt; }
        public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
        public Boolean getArchivedFromQueue() { return archivedFromQueue; }
        public void setArchivedFromQueue(Boolean archivedFromQueue) { this.archivedFromQueue = archivedFromQueue; }
        public LocalDateTime getArchivedAt() { return archivedAt; }
        public void setArchivedAt(LocalDateTime archivedAt) { this.archivedAt = archivedAt; }
        public LocalDateTime getHiddenAt() { return hiddenAt; }
        public void setHiddenAt(LocalDateTime hiddenAt) { this.hiddenAt = hiddenAt; }
        public LocalDateTime getReturnedAt() { return returnedAt; }
        public void setReturnedAt(LocalDateTime returnedAt) { this.returnedAt = returnedAt; }
        public Long getDurationSeconds() { return durationSeconds; }
        public void setDurationSeconds(Long durationSeconds) { this.durationSeconds = durationSeconds; }
        public Integer getIncidentNumber() { return incidentNumber; }
        public void setIncidentNumber(Integer incidentNumber) { this.incidentNumber = incidentNumber; }
        public String getEventSource() { return eventSource; }
        public void setEventSource(String eventSource) { this.eventSource = eventSource; }
        public String getMetadataJson() { return metadataJson; }
        public void setMetadataJson(String metadataJson) { this.metadataJson = metadataJson; }
        public String getEventId() { return eventId; }
        public void setEventId(String eventId) { this.eventId = eventId; }
        public Boolean getDuplicate() { return duplicate; }
        public void setDuplicate(Boolean duplicate) { this.duplicate = duplicate; }
        public Integer getTotalWarningCount() { return totalWarningCount; }
        public void setTotalWarningCount(Integer totalWarningCount) { this.totalWarningCount = totalWarningCount; }
    }
}
