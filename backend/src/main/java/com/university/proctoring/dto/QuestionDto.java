package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import com.university.proctoring.entity.enums.QuestionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.List;

public class QuestionDto {

    public static class OptionContentBlock {
        private String type; // "text" | "image"
        private String text;
        private String url;
        private String originalName;

        public OptionContentBlock() {}

        public OptionContentBlock(String type, String text, String url, String originalName) {
            this.type = type;
            this.text = text;
            this.url = url;
            this.originalName = originalName;
        }

        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public String getText() { return text; }
        public void setText(String text) { this.text = text; }
        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public String getOriginalName() { return originalName; }
        public void setOriginalName(String originalName) { this.originalName = originalName; }
    }

    public static class OptionItem {
        private Long id;
        @NotBlank(message = "Option label is required")
        private String optionLabel;
        private String optionText = "";
        private List<OptionContentBlock> contentBlocks;
        private String imageUrl;
        private String sourceImageUrl;
        private Boolean needsReview = false;
        private String reviewReason;
        private Boolean isCorrect = false;
        private Integer sortOrder = 0;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getOptionLabel() { return optionLabel; }
        public void setOptionLabel(String optionLabel) { this.optionLabel = optionLabel; }
        public String getOptionText() { return optionText != null ? optionText : ""; }
        public void setOptionText(String optionText) { this.optionText = optionText != null ? optionText : ""; }
        public List<OptionContentBlock> getContentBlocks() { return contentBlocks; }
        public void setContentBlocks(List<OptionContentBlock> contentBlocks) { this.contentBlocks = contentBlocks; }
        public String getImageUrl() { return imageUrl; }
        public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
        public String getSourceImageUrl() { return sourceImageUrl; }
        public void setSourceImageUrl(String sourceImageUrl) { this.sourceImageUrl = sourceImageUrl; }
        public Boolean getNeedsReview() { return Boolean.TRUE.equals(needsReview); }
        public void setNeedsReview(Boolean needsReview) { this.needsReview = Boolean.TRUE.equals(needsReview); }
        public String getReviewReason() { return reviewReason; }
        public void setReviewReason(String reviewReason) { this.reviewReason = reviewReason; }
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
        private QuestionType questionType = QuestionType.MCQ;
        private Boolean correctBooleanAnswer;
        private String expectedAnswer;
        private String markingRubric;
        private String keywords;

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
        public QuestionType getQuestionType() { return questionType; }
        public void setQuestionType(QuestionType questionType) { this.questionType = questionType; }
        public Boolean getCorrectBooleanAnswer() { return correctBooleanAnswer; }
        public void setCorrectBooleanAnswer(Boolean correctBooleanAnswer) { this.correctBooleanAnswer = correctBooleanAnswer; }
        public String getExpectedAnswer() { return expectedAnswer; }
        public void setExpectedAnswer(String expectedAnswer) { this.expectedAnswer = expectedAnswer; }
        public String getMarkingRubric() { return markingRubric; }
        public void setMarkingRubric(String markingRubric) { this.markingRubric = markingRubric; }
        public String getKeywords() { return keywords; }
        public void setKeywords(String keywords) { this.keywords = keywords; }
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
        private QuestionType questionType;
        private Boolean correctBooleanAnswer;
        private String expectedAnswer;
        private String markingRubric;
        private String keywords;
        private Long createdByAdminId;
        private Long aiJobId;
        private Integer questionOrder;
        private String imageUrl;
        private String imageOriginalName;
        private List<String> additionalImageUrls;
        private String sourceQuestionNumber;
        private String sourcePageNumbers;
        private Double extractionConfidence;
        private String extractionStatus;
        private String extractionNotes;
        private String sourceDocumentId;
        private String sourceDocumentName;
        private String sourceTopic;
        private String sourceChunkRef;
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
        public Integer getQuestionOrder() { return questionOrder; }
        public void setQuestionOrder(Integer questionOrder) { this.questionOrder = questionOrder; }
        public String getImageUrl() { return imageUrl; }
        public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
        public String getImageOriginalName() { return imageOriginalName; }
        public void setImageOriginalName(String imageOriginalName) { this.imageOriginalName = imageOriginalName; }
        public List<String> getAdditionalImageUrls() { return additionalImageUrls; }
        public void setAdditionalImageUrls(List<String> additionalImageUrls) { this.additionalImageUrls = additionalImageUrls; }
        public String getSourceQuestionNumber() { return sourceQuestionNumber; }
        public void setSourceQuestionNumber(String sourceQuestionNumber) { this.sourceQuestionNumber = sourceQuestionNumber; }
        public String getSourcePageNumbers() { return sourcePageNumbers; }
        public void setSourcePageNumbers(String sourcePageNumbers) { this.sourcePageNumbers = sourcePageNumbers; }
        public Double getExtractionConfidence() { return extractionConfidence; }
        public void setExtractionConfidence(Double extractionConfidence) { this.extractionConfidence = extractionConfidence; }
        public String getExtractionStatus() { return extractionStatus; }
        public void setExtractionStatus(String extractionStatus) { this.extractionStatus = extractionStatus; }
        public String getExtractionNotes() { return extractionNotes; }
        public void setExtractionNotes(String extractionNotes) { this.extractionNotes = extractionNotes; }
        public String getSourceDocumentId() { return sourceDocumentId; }
        public void setSourceDocumentId(String sourceDocumentId) { this.sourceDocumentId = sourceDocumentId; }
        public String getSourceDocumentName() { return sourceDocumentName; }
        public void setSourceDocumentName(String sourceDocumentName) { this.sourceDocumentName = sourceDocumentName; }
        public String getSourceTopic() { return sourceTopic; }
        public void setSourceTopic(String sourceTopic) { this.sourceTopic = sourceTopic; }
        public String getSourceChunkRef() { return sourceChunkRef; }
        public void setSourceChunkRef(String sourceChunkRef) { this.sourceChunkRef = sourceChunkRef; }
        public QuestionType getQuestionType() { return questionType; }
        public void setQuestionType(QuestionType questionType) { this.questionType = questionType; }
        public Boolean getCorrectBooleanAnswer() { return correctBooleanAnswer; }
        public void setCorrectBooleanAnswer(Boolean correctBooleanAnswer) { this.correctBooleanAnswer = correctBooleanAnswer; }
        public String getExpectedAnswer() { return expectedAnswer; }
        public void setExpectedAnswer(String expectedAnswer) { this.expectedAnswer = expectedAnswer; }
        public String getMarkingRubric() { return markingRubric; }
        public void setMarkingRubric(String markingRubric) { this.markingRubric = markingRubric; }
        public String getKeywords() { return keywords; }
        public void setKeywords(String keywords) { this.keywords = keywords; }
        public Long getCreatedByAdminId() { return createdByAdminId; }
        public void setCreatedByAdminId(Long createdByAdminId) { this.createdByAdminId = createdByAdminId; }
        public List<OptionItem> getOptions() { return options; }
        public void setOptions(List<OptionItem> options) { this.options = options; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    }
}
