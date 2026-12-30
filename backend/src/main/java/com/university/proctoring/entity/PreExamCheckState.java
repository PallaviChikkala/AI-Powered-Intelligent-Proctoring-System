package com.university.proctoring.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "pre_exam_check_states", uniqueConstraints = {
    @UniqueConstraint(name = "uq_pre_exam_student_exam", columnNames = {"student_id", "examination_id"})
})
public class PreExamCheckState {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "examination_id", nullable = false)
    private Examination examination;

    @Column(name = "id_verified", nullable = false)
    private Boolean idVerified = false;

    @Column(name = "id_attempts", nullable = false)
    private Integer idAttempts = 0;

    @Column(name = "otp_verified", nullable = false)
    private Boolean otpVerified = false;

    @Column(name = "otp_verified_at")
    private LocalDateTime otpVerifiedAt;

    @Column(name = "camera_verified", nullable = false)
    private Boolean cameraVerified = false;

    @Column(name = "camera_verified_at")
    private LocalDateTime cameraVerifiedAt;

    @Column(name = "mic_verified", nullable = false)
    private Boolean micVerified = false;

    @Column(name = "mic_verified_at")
    private LocalDateTime micVerifiedAt;

    @Column(name = "screen_share_verified", nullable = false)
    private Boolean screenShareVerified = false;

    @Column(name = "screen_share_verified_at")
    private LocalDateTime screenShareVerifiedAt;

    @Column(name = "instructions_agreed", nullable = false)
    private Boolean instructionsAgreed = false;

    @Column(name = "instructions_agreed_at")
    private LocalDateTime instructionsAgreedAt;

    @Column(name = "face_verified", nullable = false)
    private Boolean faceVerified = false;

    @Column(name = "face_verified_at")
    private LocalDateTime faceVerifiedAt;

    @Column(name = "face_verification_status", length = 32)
    private String faceVerificationStatus;

    @Column(name = "face_verification_attempts", nullable = false)
    private Integer faceVerificationAttempts = 0;

    @Column(name = "face_verification_message", length = 500)
    private String faceVerificationMessage;

    @Column(name = "face_verification_reviewed_by_admin_id")
    private Long faceVerificationReviewedByAdminId;

    @Column(name = "face_verification_reviewed_at")
    private LocalDateTime faceVerificationReviewedAt;

    @Column(name = "face_verification_override_reason", length = 500)
    private String faceVerificationOverrideReason;

    @Column(name = "face_verified_photo_id")
    private Long faceVerifiedPhotoId;

    @Column(name = "face_verified_photo_hash", length = 64)
    private String faceVerifiedPhotoHash;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void onSave() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }
    public Examination getExamination() { return examination; }
    public void setExamination(Examination examination) { this.examination = examination; }
    public Boolean getIdVerified() { return idVerified; }
    public void setIdVerified(Boolean idVerified) { this.idVerified = idVerified; }
    public Integer getIdAttempts() { return idAttempts; }
    public void setIdAttempts(Integer idAttempts) { this.idAttempts = idAttempts; }
    public Boolean getOtpVerified() { return otpVerified; }
    public void setOtpVerified(Boolean otpVerified) { this.otpVerified = otpVerified; }
    public LocalDateTime getOtpVerifiedAt() { return otpVerifiedAt; }
    public void setOtpVerifiedAt(LocalDateTime otpVerifiedAt) { this.otpVerifiedAt = otpVerifiedAt; }
    public Boolean getCameraVerified() { return cameraVerified; }
    public void setCameraVerified(Boolean cameraVerified) { this.cameraVerified = cameraVerified; }
    public LocalDateTime getCameraVerifiedAt() { return cameraVerifiedAt; }
    public void setCameraVerifiedAt(LocalDateTime cameraVerifiedAt) { this.cameraVerifiedAt = cameraVerifiedAt; }
    public Boolean getMicVerified() { return micVerified; }
    public void setMicVerified(Boolean micVerified) { this.micVerified = micVerified; }
    public LocalDateTime getMicVerifiedAt() { return micVerifiedAt; }
    public void setMicVerifiedAt(LocalDateTime micVerifiedAt) { this.micVerifiedAt = micVerifiedAt; }
    public Boolean getScreenShareVerified() { return screenShareVerified; }
    public void setScreenShareVerified(Boolean screenShareVerified) { this.screenShareVerified = screenShareVerified; }
    public LocalDateTime getScreenShareVerifiedAt() { return screenShareVerifiedAt; }
    public void setScreenShareVerifiedAt(LocalDateTime screenShareVerifiedAt) { this.screenShareVerifiedAt = screenShareVerifiedAt; }
    public Boolean getInstructionsAgreed() { return instructionsAgreed; }
    public void setInstructionsAgreed(Boolean instructionsAgreed) { this.instructionsAgreed = instructionsAgreed; }
    public LocalDateTime getInstructionsAgreedAt() { return instructionsAgreedAt; }
    public void setInstructionsAgreedAt(LocalDateTime instructionsAgreedAt) { this.instructionsAgreedAt = instructionsAgreedAt; }
    public Boolean getFaceVerified() { return faceVerified; }
    public void setFaceVerified(Boolean faceVerified) { this.faceVerified = faceVerified; }
    public LocalDateTime getFaceVerifiedAt() { return faceVerifiedAt; }
    public void setFaceVerifiedAt(LocalDateTime faceVerifiedAt) { this.faceVerifiedAt = faceVerifiedAt; }
    public String getFaceVerificationStatus() { return faceVerificationStatus; }
    public void setFaceVerificationStatus(String faceVerificationStatus) { this.faceVerificationStatus = faceVerificationStatus; }
    public Integer getFaceVerificationAttempts() { return faceVerificationAttempts; }
    public void setFaceVerificationAttempts(Integer faceVerificationAttempts) { this.faceVerificationAttempts = faceVerificationAttempts; }
    public String getFaceVerificationMessage() { return faceVerificationMessage; }
    public void setFaceVerificationMessage(String faceVerificationMessage) { this.faceVerificationMessage = faceVerificationMessage; }
    public Long getFaceVerificationReviewedByAdminId() { return faceVerificationReviewedByAdminId; }
    public void setFaceVerificationReviewedByAdminId(Long faceVerificationReviewedByAdminId) { this.faceVerificationReviewedByAdminId = faceVerificationReviewedByAdminId; }
    public LocalDateTime getFaceVerificationReviewedAt() { return faceVerificationReviewedAt; }
    public void setFaceVerificationReviewedAt(LocalDateTime faceVerificationReviewedAt) { this.faceVerificationReviewedAt = faceVerificationReviewedAt; }
    public String getFaceVerificationOverrideReason() { return faceVerificationOverrideReason; }
    public void setFaceVerificationOverrideReason(String faceVerificationOverrideReason) { this.faceVerificationOverrideReason = faceVerificationOverrideReason; }
    public Long getFaceVerifiedPhotoId() { return faceVerifiedPhotoId; }
    public void setFaceVerifiedPhotoId(Long faceVerifiedPhotoId) { this.faceVerifiedPhotoId = faceVerifiedPhotoId; }
    public String getFaceVerifiedPhotoHash() { return faceVerifiedPhotoHash; }
    public void setFaceVerifiedPhotoHash(String faceVerifiedPhotoHash) { this.faceVerifiedPhotoHash = faceVerifiedPhotoHash; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
