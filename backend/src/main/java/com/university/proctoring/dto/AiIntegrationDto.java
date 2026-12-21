package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.VerificationStatus;
import com.university.proctoring.entity.enums.ViolationSeverity;
import com.university.proctoring.entity.enums.ViolationType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public class AiIntegrationDto {

    public static class IdVerificationCallback {
        @NotNull(message = "Verification ID is required")
        private Long verificationId;
        private String extractedStudentCode;
        private BigDecimal confidenceScore;
        @NotNull(message = "Recommended status is required")
        private VerificationStatus recommendedStatus;
        private String remarks;

        public Long getVerificationId() { return verificationId; }
        public void setVerificationId(Long verificationId) { this.verificationId = verificationId; }
        public String getExtractedStudentCode() { return extractedStudentCode; }
        public void setExtractedStudentCode(String extractedStudentCode) { this.extractedStudentCode = extractedStudentCode; }
        public BigDecimal getConfidenceScore() { return confidenceScore; }
        public void setConfidenceScore(BigDecimal confidenceScore) { this.confidenceScore = confidenceScore; }
        public VerificationStatus getRecommendedStatus() { return recommendedStatus; }
        public void setRecommendedStatus(VerificationStatus recommendedStatus) { this.recommendedStatus = recommendedStatus; }
        public String getRemarks() { return remarks; }
        public void setRemarks(String remarks) { this.remarks = remarks; }
    }

    public static class MonitoringEventCallback {
        private Long attemptId;
        @NotNull(message = "Student ID is required")
        private Long studentId;
        @NotNull(message = "Examination ID is required")
        private Long examinationId;
        @NotNull(message = "Violation type is required")
        private ViolationType violationType;
        private ViolationSeverity severity = ViolationSeverity.HIGH;
        @NotBlank(message = "Description is required")
        private String description;
        private String screenshotUrl;
        private BigDecimal confidenceScore;
        private LocalDateTime occurredAt;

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
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getScreenshotUrl() { return screenshotUrl; }
        public void setScreenshotUrl(String screenshotUrl) { this.screenshotUrl = screenshotUrl; }
        public BigDecimal getConfidenceScore() { return confidenceScore; }
        public void setConfidenceScore(BigDecimal confidenceScore) { this.confidenceScore = confidenceScore; }
        public LocalDateTime getOccurredAt() { return occurredAt; }
        public void setOccurredAt(LocalDateTime occurredAt) { this.occurredAt = occurredAt; }
    }

    public static class QuestionGenerationCallback {
        @NotNull(message = "Study material ID is required")
        private Long studyMaterialId;
        private String externalJobReference;
        @NotEmpty(message = "Generated questions list cannot be empty")
        @Valid
        private List<QuestionDto.CreateOrUpdateRequest> questions;

        public Long getStudyMaterialId() { return studyMaterialId; }
        public void setStudyMaterialId(Long studyMaterialId) { this.studyMaterialId = studyMaterialId; }
        public String getExternalJobReference() { return externalJobReference; }
        public void setExternalJobReference(String externalJobReference) { this.externalJobReference = externalJobReference; }
        public List<QuestionDto.CreateOrUpdateRequest> getQuestions() { return questions; }
        public void setQuestions(List<QuestionDto.CreateOrUpdateRequest> questions) { this.questions = questions; }
    }
}
