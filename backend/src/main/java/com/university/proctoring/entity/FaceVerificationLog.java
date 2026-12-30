package com.university.proctoring.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "face_verification_logs", indexes = {
    @Index(name = "idx_face_log_student_exam", columnList = "student_id, examination_id, created_at")
})
public class FaceVerificationLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "examination_id", nullable = false)
    private Examination examination;

    @Column(name = "attempt_index", nullable = false)
    private Integer attemptIndex = 1;

    @Column(nullable = false, length = 40)
    private String outcome;

    @Column(name = "similarity_score")
    private Double similarityScore;

    @Column(name = "threshold_used")
    private Double thresholdUsed;

    @Column(name = "engine_name", length = 64)
    private String engineName;

    @Column(name = "face_count_detected")
    private Integer faceCountDetected;

    @Column(length = 500)
    private String message;

    @Column(name = "reviewed_by_admin_id")
    private Long reviewedByAdminId;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "override_reason", length = 500)
    private String overrideReason;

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
    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }
    public Examination getExamination() { return examination; }
    public void setExamination(Examination examination) { this.examination = examination; }
    public Integer getAttemptIndex() { return attemptIndex; }
    public void setAttemptIndex(Integer attemptIndex) { this.attemptIndex = attemptIndex; }
    public String getOutcome() { return outcome; }
    public void setOutcome(String outcome) { this.outcome = outcome; }
    public Double getSimilarityScore() { return similarityScore; }
    public void setSimilarityScore(Double similarityScore) { this.similarityScore = similarityScore; }
    public Double getThresholdUsed() { return thresholdUsed; }
    public void setThresholdUsed(Double thresholdUsed) { this.thresholdUsed = thresholdUsed; }
    public String getEngineName() { return engineName; }
    public void setEngineName(String engineName) { this.engineName = engineName; }
    public Integer getFaceCountDetected() { return faceCountDetected; }
    public void setFaceCountDetected(Integer faceCountDetected) { this.faceCountDetected = faceCountDetected; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public Long getReviewedByAdminId() { return reviewedByAdminId; }
    public void setReviewedByAdminId(Long reviewedByAdminId) { this.reviewedByAdminId = reviewedByAdminId; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
    public String getOverrideReason() { return overrideReason; }
    public void setOverrideReason(String overrideReason) { this.overrideReason = overrideReason; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
