package com.university.proctoring.entity;

import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import com.university.proctoring.entity.enums.QuestionType;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "questions", indexes = {
    @Index(name = "idx_question_filter", columnList = "subject, topic, difficulty, approval_status")
})
public class Question {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String subject;

    @Column(nullable = false, length = 120)
    private String topic;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private DifficultyLevel difficulty = DifficultyLevel.MEDIUM;

    @Column(name = "question_text", nullable = false, columnDefinition = "TEXT")
    private String questionText;

    @Column(columnDefinition = "TEXT")
    private String explanation;

    @Column(nullable = false)
    private Integer marks = 1;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 24)
    private QuestionSourceType sourceType = QuestionSourceType.MANUAL;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 24)
    private ApprovalStatus approvalStatus = ApprovalStatus.APPROVED;

    @Column(name = "ai_job_id")
    private Long aiJobId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "question_set_id")
    private QuestionSet questionSet;

    @Enumerated(EnumType.STRING)
    @Column(name = "question_type", nullable = false, length = 20)
    private QuestionType questionType = QuestionType.MCQ;

    @Column(name = "question_order")
    private Integer questionOrder = 1;

    @Column(name = "correct_boolean_answer")
    private Boolean correctBooleanAnswer;

    @Column(name = "expected_answer", columnDefinition = "TEXT")
    private String expectedAnswer;

    @Column(name = "marking_rubric", columnDefinition = "TEXT")
    private String markingRubric;

    @Column(columnDefinition = "TEXT")
    private String keywords;

    @Column(name = "config_json", columnDefinition = "TEXT")
    private String configJson;

    @Column(name = "required_question")
    private Boolean requiredQuestion = true;

    @Column(name = "image_url", length = 512)
    private String imageUrl;

    @Column(name = "image_original_name", length = 255)
    private String imageOriginalName;

    @Column(name = "image_storage_provider", length = 40)
    private String imageStorageProvider = "LOCAL";

    @Column(name = "source_question_number", length = 32)
    private String sourceQuestionNumber;

    @Column(name = "source_page_numbers", length = 120)
    private String sourcePageNumbers;

    @Column(name = "extraction_confidence")
    private Double extractionConfidence;

    @Column(name = "extraction_status", length = 32)
    private String extractionStatus;

    @Column(name = "extraction_notes", length = 1000)
    private String extractionNotes;

    @Column(name = "source_document_id", length = 64)
    private String sourceDocumentId;

    @Column(name = "source_document_name", length = 255)
    private String sourceDocumentName;

    @Column(name = "source_topic", length = 160)
    private String sourceTopic;

    @Column(name = "source_chunk_ref", length = 120)
    private String sourceChunkRef;

    @Column(name = "additional_images_json", columnDefinition = "TEXT")
    private String additionalImagesJson;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_admin_id")
    private Admin createdBy;

    @OneToMany(mappedBy = "question", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<QuestionOption> options = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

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
    public Admin getCreatedBy() { return createdBy; }
    public void setCreatedBy(Admin createdBy) { this.createdBy = createdBy; }
    public List<QuestionOption> getOptions() { return options; }
    public void setOptions(List<QuestionOption> options) { this.options = options; }
    public QuestionSet getQuestionSet() { return questionSet; }
    public void setQuestionSet(QuestionSet questionSet) { this.questionSet = questionSet; }
    public QuestionType getQuestionType() { return questionType; }
    public void setQuestionType(QuestionType questionType) { this.questionType = questionType; }
    public Integer getQuestionOrder() { return questionOrder; }
    public void setQuestionOrder(Integer questionOrder) { this.questionOrder = questionOrder; }
    public Boolean getCorrectBooleanAnswer() { return correctBooleanAnswer; }
    public void setCorrectBooleanAnswer(Boolean correctBooleanAnswer) { this.correctBooleanAnswer = correctBooleanAnswer; }
    public String getExpectedAnswer() { return expectedAnswer; }
    public void setExpectedAnswer(String expectedAnswer) { this.expectedAnswer = expectedAnswer; }
    public String getMarkingRubric() { return markingRubric; }
    public void setMarkingRubric(String markingRubric) { this.markingRubric = markingRubric; }
    public String getKeywords() { return keywords; }
    public void setKeywords(String keywords) { this.keywords = keywords; }
    public String getConfigJson() { return configJson; }
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    public Boolean getRequiredQuestion() { return requiredQuestion; }
    public void setRequiredQuestion(Boolean requiredQuestion) { this.requiredQuestion = requiredQuestion; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
    public String getImageOriginalName() { return imageOriginalName; }
    public void setImageOriginalName(String imageOriginalName) { this.imageOriginalName = imageOriginalName; }
    public String getImageStorageProvider() { return imageStorageProvider; }
    public void setImageStorageProvider(String imageStorageProvider) { this.imageStorageProvider = imageStorageProvider; }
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
    public String getAdditionalImagesJson() { return additionalImagesJson; }
    public void setAdditionalImagesJson(String additionalImagesJson) { this.additionalImagesJson = additionalImagesJson; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
