package com.university.proctoring.entity;

import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.RiskLevel;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "exam_attempts", uniqueConstraints = {
    @UniqueConstraint(name = "uq_attempt_exam_student_num", columnNames = {"examination_id", "student_id", "attempt_number"})
}, indexes = {
    @Index(name = "idx_attempt_status", columnList = "status, expires_at"),
    @Index(name = "idx_attempt_exam_status", columnList = "examination_id, status")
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

    @Column(name = "tab_switch_count", nullable = false)
    private Integer tabSwitchCount = 0;

    @Column(name = "screen_share_interruption_count", nullable = false)
    private Integer screenShareInterruptionCount = 0;

    @Column(name = "submission_reason", length = 48)
    private String submissionReason;

    @Column(name = "submission_summary_json", columnDefinition = "TEXT")
    private String submissionSummaryJson;

    @Column(name = "live_face_count")
    private Integer liveFaceCount = 0;

    @Column(name = "live_face_status", length = 32)
    private String liveFaceStatus = "UNKNOWN";

    @Column(name = "live_phone_detected", nullable = false)
    private Boolean livePhoneDetected = false;

    @Column(name = "live_additional_person_detected", nullable = false)
    private Boolean liveAdditionalPersonDetected = false;

    @Column(name = "live_gaze_direction", length = 32)
    private String liveGazeDirection = "UNKNOWN";

    @Column(name = "live_head_pose_direction", length = 32)
    private String liveHeadPoseDirection = "UNKNOWN";

    @Column(name = "ai_service_status", length = 32)
    private String aiServiceStatus = "INITIALIZING";

    @Column(name = "ai_last_analyzed_at")
    private LocalDateTime aiLastAnalyzedAt;

    @Column(name = "battery_start_percent")
    private Integer batteryStartPercent;

    @Column(name = "battery_end_percent")
    private Integer batteryEndPercent;

    @Column(name = "battery_last_percent")
    private Integer batteryLastPercent;

    @Column(name = "battery_charging")
    private Boolean batteryCharging;

    @Column(name = "instructions_agreed")
    private Boolean instructionsAgreed = false;

    @Column(name = "instructions_agreed_at")
    private LocalDateTime instructionsAgreedAt;

    @Column(name = "question_order_json", columnDefinition = "TEXT")
    private String questionOrderJson;

    @Column(name = "face_verified", nullable = false)
    private Boolean faceVerified = false;

    @Column(name = "face_verified_at")
    private LocalDateTime faceVerifiedAt;

    @Column(name = "face_verification_status", length = 32)
    private String faceVerificationStatus;

    @Column(name = "battery_api_available")
    private Boolean batteryApiAvailable;

    @Column(name = "connection_interruptions_count", nullable = false)
    private Integer connectionInterruptionsCount = 0;

    @Column(name = "last_latency_ms")
    private Integer lastLatencyMs;

    @Column(name = "last_connection_type", length = 32)
    private String lastConnectionType;

    @Column(name = "network_events_json", columnDefinition = "TEXT")
    private String networkEventsJson;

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
    public Integer getTabSwitchCount() { return tabSwitchCount; }
    public void setTabSwitchCount(Integer tabSwitchCount) { this.tabSwitchCount = tabSwitchCount; }
    public Integer getScreenShareInterruptionCount() { return screenShareInterruptionCount; }
    public void setScreenShareInterruptionCount(Integer screenShareInterruptionCount) { this.screenShareInterruptionCount = screenShareInterruptionCount; }
    public String getSubmissionReason() { return submissionReason; }
    public void setSubmissionReason(String submissionReason) { this.submissionReason = submissionReason; }
    public String getSubmissionSummaryJson() { return submissionSummaryJson; }
    public void setSubmissionSummaryJson(String submissionSummaryJson) { this.submissionSummaryJson = submissionSummaryJson; }
    public Integer getLiveFaceCount() { return liveFaceCount; }
    public void setLiveFaceCount(Integer liveFaceCount) { this.liveFaceCount = liveFaceCount; }
    public String getLiveFaceStatus() { return liveFaceStatus; }
    public void setLiveFaceStatus(String liveFaceStatus) { this.liveFaceStatus = liveFaceStatus; }
    public Boolean getLivePhoneDetected() { return livePhoneDetected; }
    public void setLivePhoneDetected(Boolean livePhoneDetected) { this.livePhoneDetected = livePhoneDetected; }
    public Boolean getLiveAdditionalPersonDetected() { return liveAdditionalPersonDetected; }
    public void setLiveAdditionalPersonDetected(Boolean liveAdditionalPersonDetected) { this.liveAdditionalPersonDetected = liveAdditionalPersonDetected; }
    public String getLiveGazeDirection() { return liveGazeDirection; }
    public void setLiveGazeDirection(String liveGazeDirection) { this.liveGazeDirection = liveGazeDirection; }
    public String getLiveHeadPoseDirection() { return liveHeadPoseDirection; }
    public void setLiveHeadPoseDirection(String liveHeadPoseDirection) { this.liveHeadPoseDirection = liveHeadPoseDirection; }
    public String getAiServiceStatus() { return aiServiceStatus; }
    public void setAiServiceStatus(String aiServiceStatus) { this.aiServiceStatus = aiServiceStatus; }
    public LocalDateTime getAiLastAnalyzedAt() { return aiLastAnalyzedAt; }
    public void setAiLastAnalyzedAt(LocalDateTime aiLastAnalyzedAt) { this.aiLastAnalyzedAt = aiLastAnalyzedAt; }
    public Integer getBatteryStartPercent() { return batteryStartPercent; }
    public void setBatteryStartPercent(Integer batteryStartPercent) { this.batteryStartPercent = batteryStartPercent; }
    public Integer getBatteryEndPercent() { return batteryEndPercent; }
    public void setBatteryEndPercent(Integer batteryEndPercent) { this.batteryEndPercent = batteryEndPercent; }
    public Integer getBatteryLastPercent() { return batteryLastPercent; }
    public void setBatteryLastPercent(Integer batteryLastPercent) { this.batteryLastPercent = batteryLastPercent; }
    public Boolean getBatteryCharging() { return batteryCharging; }
    public void setBatteryCharging(Boolean batteryCharging) { this.batteryCharging = batteryCharging; }
    public Boolean getBatteryApiAvailable() { return batteryApiAvailable; }
    public void setBatteryApiAvailable(Boolean batteryApiAvailable) { this.batteryApiAvailable = batteryApiAvailable; }
    public Integer getConnectionInterruptionsCount() { return connectionInterruptionsCount; }
    public void setConnectionInterruptionsCount(Integer connectionInterruptionsCount) { this.connectionInterruptionsCount = connectionInterruptionsCount; }
    public Integer getLastLatencyMs() { return lastLatencyMs; }
    public void setLastLatencyMs(Integer lastLatencyMs) { this.lastLatencyMs = lastLatencyMs; }
    public String getLastConnectionType() { return lastConnectionType; }
    public void setLastConnectionType(String lastConnectionType) { this.lastConnectionType = lastConnectionType; }
    public String getNetworkEventsJson() { return networkEventsJson; }
    public void setNetworkEventsJson(String networkEventsJson) { this.networkEventsJson = networkEventsJson; }
    public Boolean getInstructionsAgreed() { return instructionsAgreed; }
    public void setInstructionsAgreed(Boolean instructionsAgreed) { this.instructionsAgreed = instructionsAgreed; }
    public LocalDateTime getInstructionsAgreedAt() { return instructionsAgreedAt; }
    public void setInstructionsAgreedAt(LocalDateTime instructionsAgreedAt) { this.instructionsAgreedAt = instructionsAgreedAt; }
    public String getQuestionOrderJson() { return questionOrderJson; }
    public void setQuestionOrderJson(String questionOrderJson) { this.questionOrderJson = questionOrderJson; }
    public Boolean getFaceVerified() { return faceVerified; }
    public void setFaceVerified(Boolean faceVerified) { this.faceVerified = faceVerified; }
    public LocalDateTime getFaceVerifiedAt() { return faceVerifiedAt; }
    public void setFaceVerifiedAt(LocalDateTime faceVerifiedAt) { this.faceVerifiedAt = faceVerifiedAt; }
    public String getFaceVerificationStatus() { return faceVerificationStatus; }
    public void setFaceVerificationStatus(String faceVerificationStatus) { this.faceVerificationStatus = faceVerificationStatus; }
}
