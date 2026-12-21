package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.List;

public class QuestionDto {

    public static class OptionItem {
        private Long id;
        @NotBlank(message = "Option label is required")
        private String optionLabel;
        @NotBlank(message = "Option text is required")
        private String optionText;
        private Boolean isCorrect = false;
        private Integer sortOrder = 0;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getOptionLabel() { return optionLabel; }
        public void setOptionLabel(String optionLabel) { this.optionLabel = optionLabel; }
        public String getOptionText() { return optionText; }
        public void setOptionText(String optionText) { this.optionText = optionText; }
        public Boolean getIsCorrect() { return isCorrect; }
        public void setIsCorrect(Boolean isCorrect) { this.isCorrect = isCorrect; }
        public Integer getSortOrder() { return sortOrder; }
        public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    }

    public static class CreateOrUpdateRequest {
        @NotBlank(message = "Subject is required")
        private String subject;
        @NotBlank(message = "Topic is required")
        private String topic;
        @NotNull(message = "Difficulty is required")
        private DifficultyLevel difficulty = DifficultyLevel.MEDIUM;
        @NotBlank(message = "Question text is required")
        private String questionText;
        private String explanation;
        @NotNull @Min(1) @Max(100)
        private Integer marks = 1;
        private QuestionSourceType sourceType = QuestionSourceType.MANUAL;
        private ApprovalStatus approvalStatus = ApprovalStatus.APPROVED;

        @NotEmpty(message = "At least two options are required")
        @Valid
        private List<OptionItem> options;

        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public String getTopic() { return topic; }
        public void setTopic(String topic) { this.topic = topic; }
        public DifficultyLevel getDifficulty() { return difficulty; }
        public void setDifficulty(DifficultyLevel difficulty) { this.difficulty = difficulty; }
        public String getQuestionText() { return questionText; }
        public void setQuestionText(String questionText) { this.questionText = questionText; }
        public String getExplanation() { return explanation; }
        public void setExplanation(String explanation) { this.explanation = explanation; }
        public Integer getMarks() { return marks; }
        public void setMarks(Integer marks) { this.marks = marks; }
        public QuestionSourceType getSourceType() { return sourceType; }
        public void setSourceType(QuestionSourceType sourceType) { this.sourceType = sourceType; }
        public ApprovalStatus getApprovalStatus() { return approvalStatus; }
        public void setApprovalStatus(ApprovalStatus approvalStatus) { this.approvalStatus = approvalStatus; }
        public List<OptionItem> getOptions() { return options; }
        public void setOptions(List<OptionItem> options) { this.options = options; }
    }

    public static class Response {
        private Long id;
        private String subject;
        private String topic;
        private DifficultyLevel difficulty;
        private String questionText;
        private String explanation;
        private Integer marks;
        private QuestionSourceType sourceType;
        private ApprovalStatus approvalStatus;
        private Long aiJobId;
        private List<OptionItem> options;
        private LocalDateTime createdAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public String getTopic() { return topic; }
        public void setTopic(String topic) { this.topic = topic; }
        public DifficultyLevel getDifficulty() { return difficulty; }
        public void setDifficulty(DifficultyLevel difficulty) { this.difficulty = difficulty; }
        public String getQuestionText() { return questionText; }
        public void setQuestionText(String questionText) { this.questionText = questionText; }
        public String getExplanation() { return explanation; }
        public void setExplanation(String explanation) { this.explanation = explanation; }
        public Integer getMarks() { return marks; }
        public void setMarks(Integer marks) { this.marks = marks; }
        public QuestionSourceType getSourceType() { return sourceType; }
        public void setSourceType(QuestionSourceType sourceType) { this.sourceType = sourceType; }
        public ApprovalStatus getApprovalStatus() { return approvalStatus; }
        public void setApprovalStatus(ApprovalStatus approvalStatus) { this.approvalStatus = approvalStatus; }
        public Long getAiJobId() { return aiJobId; }
        public void setAiJobId(Long aiJobId) { this.aiJobId = aiJobId; }
        public List<OptionItem> getOptions() { return options; }
        public void setOptions(List<OptionItem> options) { this.options = options; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    }
}
