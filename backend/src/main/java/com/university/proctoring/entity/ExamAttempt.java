package com.university.proctoring.entity;

import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.RiskLevel;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "exam_attempts", uniqueConstraints = {
    @UniqueConstraint(name = "uq_attempt_exam_student_num", columnNames = {"examination_id", "student_id", "attempt_number"})
}, indexes = {
    @Index(name = "idx_attempt_status", columnList = "status, expires_at")
})
public class ExamAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "examination_id", nullable = false)
    private Examination examination;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @Column(name = "attempt_number", nullable = false)
    private Integer attemptNumber = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private AttemptStatus status = AttemptStatus.IN_PROGRESS;

    @Column(name = "id_verified", nullable = false)
    private Boolean idVerified = false;

    @Column(name = "camera_active", nullable = false)
    private Boolean cameraActive = false;

    @Column(name = "microphone_active", nullable = false)
    private Boolean microphoneActive = false;

    @Column(name = "screen_share_active", nullable = false)
    private Boolean screenShareActive = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 16)
    private RiskLevel riskLevel = RiskLevel.LOW;

    @Column(name = "violation_count", nullable = false)
    private Integer violationCount = 0;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    @Column(name = "last_heartbeat_at")
    private LocalDateTime lastHeartbeatAt;

    @Column(name = "client_browser_info", length = 255)
    private String clientBrowserInfo;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Examination getExamination() { return examination; }
    public void setExamination(Examination examination) { this.examination = examination; }
    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }
    public Integer getAttemptNumber() { return attemptNumber; }
    public void setAttemptNumber(Integer attemptNumber) { this.attemptNumber = attemptNumber; }
    public AttemptStatus getStatus() { return status; }
    public void setStatus(AttemptStatus status) { this.status = status; }
    public Boolean getIdVerified() { return idVerified; }
    public void setIdVerified(Boolean idVerified) { this.idVerified = idVerified; }
    public Boolean getCameraActive() { return cameraActive; }
    public void setCameraActive(Boolean cameraActive) { this.cameraActive = cameraActive; }
    public Boolean getMicrophoneActive() { return microphoneActive; }
    public void setMicrophoneActive(Boolean microphoneActive) { this.microphoneActive = microphoneActive; }
    public Boolean getScreenShareActive() { return screenShareActive; }
    public void setScreenShareActive(Boolean screenShareActive) { this.screenShareActive = screenShareActive; }
    public RiskLevel getRiskLevel() { return riskLevel; }
    public void setRiskLevel(RiskLevel riskLevel) { this.riskLevel = riskLevel; }
    public Integer getViolationCount() { return violationCount; }
    public void setViolationCount(Integer violationCount) { this.violationCount = violationCount; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public LocalDateTime getLastHeartbeatAt() { return lastHeartbeatAt; }
    public void setLastHeartbeatAt(LocalDateTime lastHeartbeatAt) { this.lastHeartbeatAt = lastHeartbeatAt; }
    public String getClientBrowserInfo() { return clientBrowserInfo; }
    public void setClientBrowserInfo(String clientBrowserInfo) { this.clientBrowserInfo = clientBrowserInfo; }
}
