package com.university.proctoring.entity;

import com.university.proctoring.entity.enums.VerificationStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "id_verifications", indexes = {
    @Index(name = "idx_id_verif_student_status", columnList = "student_id, status")
})
public class IdVerification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "examination_id")
    private Examination examination;

    @Column(name = "id_card_image_url", nullable = false, length = 512)
    private String idCardImageUrl;

    @Column(name = "storage_provider", nullable = false, length = 40)
    private String storageProvider = "LOCAL";

    @Column(name = "capture_method", nullable = false, length = 32)
    private String captureMethod = "UPLOAD";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private VerificationStatus status = VerificationStatus.PENDING;

    @Column(name = "ai_confidence_score", precision = 5, scale = 2)
    private BigDecimal aiConfidenceScore;

    @Column(name = "ai_extracted_code", length = 64)
    private String aiExtractedCode;

    @Column(name = "ai_extracted_name", length = 120)
    private String aiExtractedName;

    @Column(name = "ai_match_remarks", length = 500)
    private String aiMatchRemarks;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "reviewer_remarks", length = 500)
    private String reviewerRemarks;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_admin_id")
    private Admin reviewedBy;

    @Column(name = "submitted_at", nullable = false, updatable = false)
    private LocalDateTime submittedAt;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @PrePersist
    protected void onCreate() {
        if (this.submittedAt == null) {
            this.submittedAt = LocalDateTime.now();
        }
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }
    public Examination getExamination() { return examination; }
    public void setExamination(Examination examination) { this.examination = examination; }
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
    public Admin getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(Admin reviewedBy) { this.reviewedBy = reviewedBy; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
}
