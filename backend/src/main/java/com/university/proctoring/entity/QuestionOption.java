package com.university.proctoring.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "question_options", indexes = {
    @Index(name = "idx_option_question", columnList = "question_id")
})
public class QuestionOption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "question_id", nullable = false)
    private Question question;

    @Column(name = "option_label", nullable = false, length = 8)
    private String optionLabel;

    @Column(name = "option_text", nullable = false, columnDefinition = "TEXT")
    private String optionText = "";

    @Column(name = "content_blocks_json", columnDefinition = "TEXT")
    private String contentBlocksJson;

    @Column(name = "image_url", length = 512)
    private String imageUrl;

    @Column(name = "source_image_url", length = 512)
    private String sourceImageUrl;

    @Column(name = "needs_review", nullable = false, columnDefinition = "BOOLEAN DEFAULT FALSE")
    private Boolean needsReview = false;

    @Column(name = "review_reason", length = 500)
    private String reviewReason;

    @Column(name = "is_correct", nullable = false)
    private Boolean isCorrect = false;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 0;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Question getQuestion() { return question; }
    public void setQuestion(Question question) { this.question = question; }
    public String getOptionLabel() { return optionLabel; }
    public void setOptionLabel(String optionLabel) { this.optionLabel = optionLabel; }
    public String getOptionText() { return optionText; }
    public void setOptionText(String optionText) { this.optionText = optionText != null ? optionText : ""; }
    public String getContentBlocksJson() { return contentBlocksJson; }
    public void setContentBlocksJson(String contentBlocksJson) { this.contentBlocksJson = contentBlocksJson; }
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
