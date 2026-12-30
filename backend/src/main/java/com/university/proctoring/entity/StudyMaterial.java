package com.university.proctoring.entity;

import com.university.proctoring.entity.enums.AiJobStatus;
import com.university.proctoring.entity.enums.StudyMaterialSourceType;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "study_materials", indexes = {
    @Index(name = "idx_sm_status", columnList = "ai_job_status, created_at")
})
public class StudyMaterial {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 100)
    private String subject;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 24)
    private StudyMaterialSourceType sourceType;

    @Column(name = "file_url", nullable = false, length = 512)
    private String fileUrl;

    @Column(name = "original_filename", length = 512)
    private String originalFilename;

    @Column(name = "requested_quantity", nullable = false)
    private Integer requestedQuantity = 10;

    @Column(name = "target_difficulty", nullable = false, length = 16)
    private String targetDifficulty = "MIXED";

    @Enumerated(EnumType.STRING)
    @Column(name = "ai_job_status", nullable = false, length = 24)
    private AiJobStatus aiJobStatus = AiJobStatus.AWAITING_REVIEW;

    @Column(name = "external_job_reference", length = 120)
    private String externalJobReference;

    @Column(name = "failure_reason", length = 1000)
    private String failureReason;

    @Lob
    @Column(name = "extracted_text", columnDefinition = "LONGTEXT")
    private String extractedText;

    @Lob
    @Column(name = "documents_metadata_json", columnDefinition = "LONGTEXT")
    private String documentsMetadataJson;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploaded_by_admin_id")
    private Admin uploadedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
    }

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
    public String getExtractedText() { return extractedText; }
    public void setExtractedText(String extractedText) { this.extractedText = extractedText; }
    public String getDocumentsMetadataJson() { return documentsMetadataJson; }
    public void setDocumentsMetadataJson(String documentsMetadataJson) { this.documentsMetadataJson = documentsMetadataJson; }
    public Admin getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(Admin uploadedBy) { this.uploadedBy = uploadedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
