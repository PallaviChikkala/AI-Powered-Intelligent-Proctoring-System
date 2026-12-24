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
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
