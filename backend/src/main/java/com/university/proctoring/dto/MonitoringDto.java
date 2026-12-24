package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.RiskLevel;
import java.time.LocalDateTime;
import java.util.List;

public class MonitoringDto {

    public static class LiveSessionView {
        private Long attemptId;
        private Long studentId;
        private String studentCode;
        private String studentName;
        private String department;
        private String branch;
        private Long examinationId;
        private String examCode;
        private String examinationName;
        private AttemptStatus attemptStatus;
        private Boolean cameraActive;
        private Boolean microphoneActive;
        private Boolean screenShareActive;
        private Integer incidentCount;
        private RiskLevel riskStatus;
        private LocalDateTime startedAt;
        private LocalDateTime expiresAt;
        private LocalDateTime lastHeartbeatAt;
        private Integer tabSwitchCount;
        private Integer screenShareInterruptionCount;
        private Integer liveFaceCount;
        private String liveFaceStatus;
        private Boolean livePhoneDetected;
        private Boolean liveAdditionalPersonDetected;
        private String liveGazeDirection;
        private String liveHeadPoseDirection;
        private String aiServiceStatus;
        private LocalDateTime aiLastAnalyzedAt;

        public Long getAttemptId() { return attemptId; }
        public void setAttemptId(Long attemptId) { this.attemptId = attemptId; }
        public Long getStudentId() { return studentId; }
        public void setStudentId(Long studentId) { this.studentId = studentId; }
        public String getStudentCode() { return studentCode; }
        public void setStudentCode(String studentCode) { this.studentCode = studentCode; }
        public String getStudentName() { return studentName; }
        public void setStudentName(String studentName) { this.studentName = studentName; }
        public String getDepartment() { return department; }
        public void setDepartment(String department) { this.department = department; }
        public String getBranch() { return branch; }
        public void setBranch(String branch) { this.branch = branch; }
        public Long getExaminationId() { return examinationId; }
        public void setExaminationId(Long examinationId) { this.examinationId = examinationId; }
        public String getExamCode() { return examCode; }
        public void setExamCode(String examCode) { this.examCode = examCode; }
        public String getExaminationName() { return examinationName; }
        public void setExaminationName(String examinationName) { this.examinationName = examinationName; }
        public AttemptStatus getAttemptStatus() { return attemptStatus; }
        public void setAttemptStatus(AttemptStatus attemptStatus) { this.attemptStatus = attemptStatus; }
        public Boolean getCameraActive() { return cameraActive; }
        public void setCameraActive(Boolean cameraActive) { this.cameraActive = cameraActive; }
        public Boolean getMicrophoneActive() { return microphoneActive; }
        public void setMicrophoneActive(Boolean microphoneActive) { this.microphoneActive = microphoneActive; }
        public Boolean getScreenShareActive() { return screenShareActive; }
        public void setScreenShareActive(Boolean screenShareActive) { this.screenShareActive = screenShareActive; }
        public Integer getIncidentCount() { return incidentCount; }
        public void setIncidentCount(Integer incidentCount) { this.incidentCount = incidentCount; }
        public RiskLevel getRiskStatus() { return riskStatus; }
        public void setRiskStatus(RiskLevel riskStatus) { this.riskStatus = riskStatus; }
        public LocalDateTime getStartedAt() { return startedAt; }
        public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
        public LocalDateTime getExpiresAt() { return expiresAt; }
        public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
        public LocalDateTime getLastHeartbeatAt() { return lastHeartbeatAt; }
        public void setLastHeartbeatAt(LocalDateTime lastHeartbeatAt) { this.lastHeartbeatAt = lastHeartbeatAt; }
        public Integer getTabSwitchCount() { return tabSwitchCount; }
        public void setTabSwitchCount(Integer tabSwitchCount) { this.tabSwitchCount = tabSwitchCount; }
        public Integer getScreenShareInterruptionCount() { return screenShareInterruptionCount; }
        public void setScreenShareInterruptionCount(Integer screenShareInterruptionCount) { this.screenShareInterruptionCount = screenShareInterruptionCount; }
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
    }

    public static class LiveSessionDetailView {
        private LiveSessionView session;
        private List<ViolationDto.Response> violations;

        public LiveSessionView getSession() { return session; }
        public void setSession(LiveSessionView session) { this.session = session; }
        public List<ViolationDto.Response> getViolations() { return violations; }
        public void setViolations(List<ViolationDto.Response> violations) { this.violations = violations; }
    }
}
