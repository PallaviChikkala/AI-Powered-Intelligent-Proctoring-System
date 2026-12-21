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
        private LocalDateTime createdAt;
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
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
        public List<QuestionDto.Response> getDraftQuestions() { return draftQuestions; }
        public void setDraftQuestions(List<QuestionDto.Response> draftQuestions) { this.draftQuestions = draftQuestions; }
    }
}
