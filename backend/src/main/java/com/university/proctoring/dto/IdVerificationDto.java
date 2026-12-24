package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.VerificationStatus;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public class IdVerificationDto {

    public static class ReviewRequest {
        @NotNull(message = "Verification status is required")
        private VerificationStatus status;
        private String reviewerRemarks;
        private Long adminId;

        public VerificationStatus getStatus() { return status; }
        public void setStatus(VerificationStatus status) { this.status = status; }
        public String getReviewerRemarks() { return reviewerRemarks; }
        public void setReviewerRemarks(String reviewerRemarks) { this.reviewerRemarks = reviewerRemarks; }
        public Long getAdminId() { return adminId; }
        public void setAdminId(Long adminId) { this.adminId = adminId; }
    }

    public static class Response {
        private Long id;
        private Long studentId;
        private Long examinationId;
        private String studentCode;
        private String studentName;
        private String department;
        private String idCardImageUrl;
        private String storageProvider;
        private String captureMethod;
        private VerificationStatus status;
        private BigDecimal aiConfidenceScore;
        private String aiExtractedCode;
        private String aiExtractedName;
        private String aiMatchRemarks;
        private String failureReason;
        private String reviewerRemarks;
        private LocalDateTime submittedAt;
        private LocalDateTime reviewedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getStudentId() { return studentId; }
        public void setStudentId(Long studentId) { this.studentId = studentId; }
        public Long getExaminationId() { return examinationId; }
        public void setExaminationId(Long examinationId) { this.examinationId = examinationId; }
        public String getStudentCode() { return studentCode; }
        public void setStudentCode(String studentCode) { this.studentCode = studentCode; }
        public String getStudentName() { return studentName; }
        public void setStudentName(String studentName) { this.studentName = studentName; }
        public String getDepartment() { return department; }
        public void setDepartment(String department) { this.department = department; }
        public String getIdCardImageUrl() { return idCardImageUrl; }
        public void setIdCardImageUrl(String idCardImageUrl) { this.idCardImageUrl = idCardImageUrl; }
        public String getStorageProvider() { return storageProvider; }
        public void setStorageProvider(String storageProvider) { this.storageProvider = storageProvider; }
        public String getCaptureMethod() { return captureMethod; }
        public void setCaptureMethod(String captureMethod) { this.captureMethod = captureMethod; }
        public VerificationStatus getStatus() { return status; }
        public void setStatus(VerificationStatus status) { this.status = status; }
        public BigDecimal getAiConfidenceScore() { return aiConfidenceScore; }
        public void setAiConfidenceScore(BigDecimal aiConfidenceScore) { this.aiConfidenceScore = aiConfidenceScore; }
        public String getAiExtractedCode() { return aiExtractedCode; }
        public void setAiExtractedCode(String aiExtractedCode) { this.aiExtractedCode = aiExtractedCode; }
        public String getAiExtractedName() { return aiExtractedName; }
        public void setAiExtractedName(String aiExtractedName) { this.aiExtractedName = aiExtractedName; }
        public String getAiMatchRemarks() { return aiMatchRemarks; }
        public void setAiMatchRemarks(String aiMatchRemarks) { this.aiMatchRemarks = aiMatchRemarks; }
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
        public String getReviewerRemarks() { return reviewerRemarks; }
        public void setReviewerRemarks(String reviewerRemarks) { this.reviewerRemarks = reviewerRemarks; }
        public LocalDateTime getSubmittedAt() { return submittedAt; }
        public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
        public LocalDateTime getReviewedAt() { return reviewedAt; }
        public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
    }
}
