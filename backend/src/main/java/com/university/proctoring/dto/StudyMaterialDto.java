package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.AiJobStatus;
import com.university.proctoring.entity.enums.StudyMaterialSourceType;
import java.time.LocalDateTime;
import java.util.List;

public class StudyMaterialDto {

    public static class GoogleDriveGenerateRequest {
        private String title;
        private String subject;
        private String googleDriveUrl;
        private Integer requestedQuantity = 10;
        private String targetDifficulty = "MIXED";

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public String getGoogleDriveUrl() { return googleDriveUrl; }
        public void setGoogleDriveUrl(String googleDriveUrl) { this.googleDriveUrl = googleDriveUrl; }
        public Integer getRequestedQuantity() { return requestedQuantity; }
        public void setRequestedQuantity(Integer requestedQuantity) { this.requestedQuantity = requestedQuantity; }
        public String getTargetDifficulty() { return targetDifficulty; }
        public void setTargetDifficulty(String targetDifficulty) { this.targetDifficulty = targetDifficulty; }
    }

    public static class Response {
        private Long id;
        private String title;
        private String subject;
        private StudyMaterialSourceType sourceType;
        private String fileUrl;
        private String originalFilename;
        private Integer requestedQuantity;
        private String targetDifficulty;
        private AiJobStatus aiJobStatus;
        private String externalJobReference;
        private String failureReason;
        private LocalDateTime createdAt;
        private Integer pageCount;
        private Integer totalDetectedInSource;
        private String appliedFilter;
        private Boolean ocrUsed;
        private Boolean answerKeyDetected;
        private Integer unassignedImageCount;
        private List<String> warnings;
        private List<java.util.Map<String, Object>> documents;
        private java.util.Map<String, Integer> distributionSummary;
        private List<QuestionDto.Response> draftQuestions;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public StudyMaterialSourceType getSourceType() { return sourceType; }
        public void setSourceType(StudyMaterialSourceType sourceType) { this.sourceType = sourceType; }
        public String getFileUrl() { return fileUrl; }
        public void setFileUrl(String fileUrl) { this.fileUrl = fileUrl; }
        public String getOriginalFilename() { return originalFilename; }
        public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }
        public Integer getRequestedQuantity() { return requestedQuantity; }
        public void setRequestedQuantity(Integer requestedQuantity) { this.requestedQuantity = requestedQuantity; }
        public String getTargetDifficulty() { return targetDifficulty; }
        public void setTargetDifficulty(String targetDifficulty) { this.targetDifficulty = targetDifficulty; }
        public AiJobStatus getAiJobStatus() { return aiJobStatus; }
        public void setAiJobStatus(AiJobStatus aiJobStatus) { this.aiJobStatus = aiJobStatus; }
        public String getExternalJobReference() { return externalJobReference; }
        public void setExternalJobReference(String externalJobReference) { this.externalJobReference = externalJobReference; }
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
        public Integer getPageCount() { return pageCount; }
        public void setPageCount(Integer pageCount) { this.pageCount = pageCount; }
        public Integer getTotalDetectedInSource() { return totalDetectedInSource; }
        public void setTotalDetectedInSource(Integer totalDetectedInSource) { this.totalDetectedInSource = totalDetectedInSource; }
        public String getAppliedFilter() { return appliedFilter; }
        public void setAppliedFilter(String appliedFilter) { this.appliedFilter = appliedFilter; }
        public Boolean getOcrUsed() { return ocrUsed; }
        public void setOcrUsed(Boolean ocrUsed) { this.ocrUsed = ocrUsed; }
        public Boolean getAnswerKeyDetected() { return answerKeyDetected; }
        public void setAnswerKeyDetected(Boolean answerKeyDetected) { this.answerKeyDetected = answerKeyDetected; }
        public Integer getUnassignedImageCount() { return unassignedImageCount; }
        public void setUnassignedImageCount(Integer unassignedImageCount) { this.unassignedImageCount = unassignedImageCount; }
        public List<String> getWarnings() { return warnings; }
        public void setWarnings(List<String> warnings) { this.warnings = warnings; }
        public List<java.util.Map<String, Object>> getDocuments() { return documents; }
        public void setDocuments(List<java.util.Map<String, Object>> documents) { this.documents = documents; }
        public java.util.Map<String, Integer> getDistributionSummary() { return distributionSummary; }
        public void setDistributionSummary(java.util.Map<String, Integer> distributionSummary) { this.distributionSummary = distributionSummary; }
        public List<QuestionDto.Response> getDraftQuestions() { return draftQuestions; }
        public void setDraftQuestions(List<QuestionDto.Response> draftQuestions) { this.draftQuestions = draftQuestions; }
    }
}
