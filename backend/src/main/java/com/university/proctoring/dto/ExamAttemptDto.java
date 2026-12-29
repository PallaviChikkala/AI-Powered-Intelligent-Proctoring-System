package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.RiskLevel;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.List;

public class ExamAttemptDto {

    public static class StartRequest {
        @NotNull(message = "Examination ID is required")
        private Long examinationId;
        @NotNull(message = "Student ID is required")
        private Long studentId;
        private Boolean idVerified = false;
        private Boolean cameraActive = false;
        private Boolean microphoneActive = false;
        private Boolean screenShareActive = false;
        private String screenShareSessionToken;
        private String clientBrowserInfo;
        private Integer batteryPercent;
        private Boolean batteryCharging;
        private Boolean batteryApiAvailable;
        private Boolean instructionsAgreed = false;

        public Long getExaminationId() { return examinationId; }
        public void setExaminationId(Long examinationId) { this.examinationId = examinationId; }
        public Long getStudentId() { return studentId; }
        public void setStudentId(Long studentId) { this.studentId = studentId; }
        public Boolean getIdVerified() { return idVerified; }
        public void setIdVerified(Boolean idVerified) { this.idVerified = idVerified; }
        public Boolean getCameraActive() { return cameraActive; }
        public void setCameraActive(Boolean cameraActive) { this.cameraActive = cameraActive; }
        public Boolean getMicrophoneActive() { return microphoneActive; }
        public void setMicrophoneActive(Boolean microphoneActive) { this.microphoneActive = microphoneActive; }
        public Boolean getScreenShareActive() { return screenShareActive; }
        public void setScreenShareActive(Boolean screenShareActive) { this.screenShareActive = screenShareActive; }
        public String getScreenShareSessionToken() { return screenShareSessionToken; }
        public void setScreenShareSessionToken(String screenShareSessionToken) { this.screenShareSessionToken = screenShareSessionToken; }
        public String getClientBrowserInfo() { return clientBrowserInfo; }
        public void setClientBrowserInfo(String clientBrowserInfo) { this.clientBrowserInfo = clientBrowserInfo; }
        public Integer getBatteryPercent() { return batteryPercent; }
        public void setBatteryPercent(Integer batteryPercent) { this.batteryPercent = batteryPercent; }
        public Boolean getBatteryCharging() { return batteryCharging; }
        public void setBatteryCharging(Boolean batteryCharging) { this.batteryCharging = batteryCharging; }
        public Boolean getBatteryApiAvailable() { return batteryApiAvailable; }
        public void setBatteryApiAvailable(Boolean batteryApiAvailable) { this.batteryApiAvailable = batteryApiAvailable; }
        public Boolean getInstructionsAgreed() { return instructionsAgreed; }
        public void setInstructionsAgreed(Boolean instructionsAgreed) { this.instructionsAgreed = instructionsAgreed; }
    }

    public static class SaveAnswerRequest {
        @NotNull(message = "Question ID is required")
        private Long questionId;
        private Long selectedOptionId;
        private List<Long> selectedOptionIds;
        private String submittedTextAnswer;
        private Boolean submittedBooleanAnswer;
        private Boolean markedForReview = false;

        public Long getQuestionId() { return questionId; }
        public void setQuestionId(Long questionId) { this.questionId = questionId; }
        public Long getSelectedOptionId() { return selectedOptionId; }
        public void setSelectedOptionId(Long selectedOptionId) { this.selectedOptionId = selectedOptionId; }
        public List<Long> getSelectedOptionIds() { return selectedOptionIds; }
        public void setSelectedOptionIds(List<Long> selectedOptionIds) { this.selectedOptionIds = selectedOptionIds; }
        public String getSubmittedTextAnswer() { return submittedTextAnswer; }
        public void setSubmittedTextAnswer(String submittedTextAnswer) { this.submittedTextAnswer = submittedTextAnswer; }
        public Boolean getSubmittedBooleanAnswer() { return submittedBooleanAnswer; }
        public void setSubmittedBooleanAnswer(Boolean submittedBooleanAnswer) { this.submittedBooleanAnswer = submittedBooleanAnswer; }
        public Boolean getMarkedForReview() { return markedForReview; }
        public void setMarkedForReview(Boolean markedForReview) { this.markedForReview = markedForReview; }
    }

    public static class TelemetryUpdateRequest {
        private Boolean cameraActive;
        private Boolean microphoneActive;
        private Boolean screenShareActive;
        private Integer batteryPercent;
        private Boolean batteryCharging;
        private Boolean batteryApiAvailable;
        private Boolean instructionsAgreed = false;
        private Integer latencyMs;
        private String connectionType;
        private String networkEvent; // DISCONNECTED | RECONNECTED | HIGH_LATENCY
        private String eventTimestamp;

        public Boolean getCameraActive() { return cameraActive; }
        public void setCameraActive(Boolean cameraActive) { this.cameraActive = cameraActive; }
        public Boolean getMicrophoneActive() { return microphoneActive; }
        public void setMicrophoneActive(Boolean microphoneActive) { this.microphoneActive = microphoneActive; }
        public Boolean getScreenShareActive() { return screenShareActive; }
        public void setScreenShareActive(Boolean screenShareActive) { this.screenShareActive = screenShareActive; }
        public Integer getBatteryPercent() { return batteryPercent; }
        public void setBatteryPercent(Integer batteryPercent) { this.batteryPercent = batteryPercent; }
        public Boolean getBatteryCharging() { return batteryCharging; }
        public void setBatteryCharging(Boolean batteryCharging) { this.batteryCharging = batteryCharging; }
        public Boolean getBatteryApiAvailable() { return batteryApiAvailable; }
        public void setBatteryApiAvailable(Boolean batteryApiAvailable) { this.batteryApiAvailable = batteryApiAvailable; }
        public Integer getLatencyMs() { return latencyMs; }
        public void setLatencyMs(Integer latencyMs) { this.latencyMs = latencyMs; }
        public String getConnectionType() { return connectionType; }
        public void setConnectionType(String connectionType) { this.connectionType = connectionType; }
        public String getNetworkEvent() { return networkEvent; }
        public void setNetworkEvent(String networkEvent) { this.networkEvent = networkEvent; }
        public String getEventTimestamp() { return eventTimestamp; }
        public void setEventTimestamp(String eventTimestamp) { this.eventTimestamp = eventTimestamp; }
    }

    public static class ExamQuestionItem {
        private Long questionId;
        private Integer questionOrder;
        private String subject;
        private String topic;
        private String questionText;
        private String questionType;
        private String imageUrl;
        private String imageOriginalName;
        private List<String> additionalImageUrls;
        private Integer marks;
        private Long selectedOptionId;
        private List<Long> selectedOptionIds;
        private String submittedTextAnswer;
        private Boolean submittedBooleanAnswer;
        private Boolean markedForReview;
        private List<OptionView> options;

        public Long getQuestionId() { return questionId; }
        public void setQuestionId(Long questionId) { this.questionId = questionId; }
        public Integer getQuestionOrder() { return questionOrder; }
        public void setQuestionOrder(Integer questionOrder) { this.questionOrder = questionOrder; }
        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public String getTopic() { return topic; }
        public void setTopic(String topic) { this.topic = topic; }
        public String getQuestionText() { return questionText; }
        public void setQuestionText(String questionText) { this.questionText = questionText; }
        public String getQuestionType() { return questionType; }
        public void setQuestionType(String questionType) { this.questionType = questionType; }
        public String getImageUrl() { return imageUrl; }
        public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
        public String getImageOriginalName() { return imageOriginalName; }
        public void setImageOriginalName(String imageOriginalName) { this.imageOriginalName = imageOriginalName; }
        public List<String> getAdditionalImageUrls() { return additionalImageUrls; }
        public void setAdditionalImageUrls(List<String> additionalImageUrls) { this.additionalImageUrls = additionalImageUrls; }
        public Integer getMarks() { return marks; }
        public void setMarks(Integer marks) { this.marks = marks; }
        public Long getSelectedOptionId() { return selectedOptionId; }
        public void setSelectedOptionId(Long selectedOptionId) { this.selectedOptionId = selectedOptionId; }
        public List<Long> getSelectedOptionIds() { return selectedOptionIds; }
        public void setSelectedOptionIds(List<Long> selectedOptionIds) { this.selectedOptionIds = selectedOptionIds; }
        public String getSubmittedTextAnswer() { return submittedTextAnswer; }
        public void setSubmittedTextAnswer(String submittedTextAnswer) { this.submittedTextAnswer = submittedTextAnswer; }
        public Boolean getSubmittedBooleanAnswer() { return submittedBooleanAnswer; }
        public void setSubmittedBooleanAnswer(Boolean submittedBooleanAnswer) { this.submittedBooleanAnswer = submittedBooleanAnswer; }
        public Boolean getMarkedForReview() { return markedForReview; }
        public void setMarkedForReview(Boolean markedForReview) { this.markedForReview = markedForReview; }
        public List<OptionView> getOptions() { return options; }
        public void setOptions(List<OptionView> options) { this.options = options; }
    }

    public static class OptionView {
        private Long id;
        private String optionLabel;
        private String optionText;
        private List<QuestionDto.OptionContentBlock> contentBlocks;
        private String imageUrl;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getOptionLabel() { return optionLabel; }
        public void setOptionLabel(String optionLabel) { this.optionLabel = optionLabel; }
        public String getOptionText() { return optionText; }
        public void setOptionText(String optionText) { this.optionText = optionText; }
        public List<QuestionDto.OptionContentBlock> getContentBlocks() { return contentBlocks; }
        public void setContentBlocks(List<QuestionDto.OptionContentBlock> contentBlocks) { this.contentBlocks = contentBlocks; }
        public String getImageUrl() { return imageUrl; }
        public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
    }

    public record ViolationCountItem(
        String violationType,
        String label,
        int count
    ) {}

    public record ViolationTimelineItem(
        Long id,
        String eventId,
        String violationType,
        String label,
        String severity,
        String description,
        LocalDateTime occurredAt
    ) {}

    public record SubmissionSummary(
        String status,
        String submissionReason,
        String reasonMessage,
        int totalConfirmedViolations,
        int maxWarnings,
        LocalDateTime submittedAt,
        List<ViolationCountItem> violationBreakdown,
        List<ViolationTimelineItem> violationTimeline
    ) {}

    public static class AttemptSessionResponse {
        private Long attemptId;
        private Long examinationId;
        private String examCode;
        private String examTitle;
        private String instructions;
        private Long studentId;
        private String studentCode;
        private String studentName;
        private AttemptStatus status;
        private Integer durationMinutes;
        private Integer totalMarks;
        private LocalDateTime startedAt;
        private LocalDateTime expiresAt;
        private LocalDateTime serverNow;
        private long remainingSeconds;
        private Boolean cameraActive;
        private Boolean microphoneActive;
        private Boolean screenShareActive;
        private RiskLevel riskLevel;
        private Integer violationCount;
        private Integer tabSwitchCount;
        private String tabSwitchPolicy;
        private Integer maxTabSwitches;
        private Boolean requireScreenShare;
        private Boolean blockOnScreenShareStop;
        private String screenShareStatus;
        private String screenShareSessionToken;
        private String submissionReason;
        private LocalDateTime submittedAt;
        private Integer maxWarnings;
        private String submissionSummaryMessage;
        private List<ViolationCountItem> violationBreakdown;
        private List<ViolationTimelineItem> violationTimeline;
        private Boolean requireSafeExamBrowser;
        private Boolean sebVerified;
        private String sebMode;
        private Integer batteryStartPercent;
        private Integer batteryEndPercent;
        private Integer batteryLastPercent;
        private Boolean batteryCharging;
        private Integer connectionInterruptionsCount;
        private Integer lastLatencyMs;
        private String lastConnectionType;
        private List<ExamQuestionItem> questions;

        public Long getAttemptId() { return attemptId; }
        public void setAttemptId(Long attemptId) { this.attemptId = attemptId; }
        public Long getExaminationId() { return examinationId; }
        public void setExaminationId(Long examinationId) { this.examinationId = examinationId; }
        public String getExamCode() { return examCode; }
        public void setExamCode(String examCode) { this.examCode = examCode; }
        public String getExamTitle() { return examTitle; }
        public void setExamTitle(String examTitle) { this.examTitle = examTitle; }
        public String getInstructions() { return instructions; }
        public void setInstructions(String instructions) { this.instructions = instructions; }
        public Long getStudentId() { return studentId; }
        public void setStudentId(Long studentId) { this.studentId = studentId; }
        public String getStudentCode() { return studentCode; }
        public void setStudentCode(String studentCode) { this.studentCode = studentCode; }
        public String getStudentName() { return studentName; }
        public void setStudentName(String studentName) { this.studentName = studentName; }
        public AttemptStatus getStatus() { return status; }
        public void setStatus(AttemptStatus status) { this.status = status; }
        public Integer getDurationMinutes() { return durationMinutes; }
        public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }
        public Integer getTotalMarks() { return totalMarks; }
        public void setTotalMarks(Integer totalMarks) { this.totalMarks = totalMarks; }
        public LocalDateTime getStartedAt() { return startedAt; }
        public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
        public LocalDateTime getExpiresAt() { return expiresAt; }
        public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
        public LocalDateTime getServerNow() { return serverNow; }
        public void setServerNow(LocalDateTime serverNow) { this.serverNow = serverNow; }
        public long getRemainingSeconds() { return remainingSeconds; }
        public void setRemainingSeconds(long remainingSeconds) { this.remainingSeconds = remainingSeconds; }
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
        public Integer getTabSwitchCount() { return tabSwitchCount; }
        public void setTabSwitchCount(Integer tabSwitchCount) { this.tabSwitchCount = tabSwitchCount; }
        public String getTabSwitchPolicy() { return tabSwitchPolicy; }
        public void setTabSwitchPolicy(String tabSwitchPolicy) { this.tabSwitchPolicy = tabSwitchPolicy; }
        public Integer getMaxTabSwitches() { return maxTabSwitches; }
        public void setMaxTabSwitches(Integer maxTabSwitches) { this.maxTabSwitches = maxTabSwitches; }
        public Boolean getRequireScreenShare() { return requireScreenShare; }
        public void setRequireScreenShare(Boolean requireScreenShare) { this.requireScreenShare = requireScreenShare; }
        public Boolean getBlockOnScreenShareStop() { return blockOnScreenShareStop; }
        public void setBlockOnScreenShareStop(Boolean blockOnScreenShareStop) { this.blockOnScreenShareStop = blockOnScreenShareStop; }
        public String getScreenShareStatus() { return screenShareStatus; }
        public void setScreenShareStatus(String screenShareStatus) { this.screenShareStatus = screenShareStatus; }
        public String getScreenShareSessionToken() { return screenShareSessionToken; }
        public void setScreenShareSessionToken(String screenShareSessionToken) { this.screenShareSessionToken = screenShareSessionToken; }
        public String getSubmissionReason() { return submissionReason; }
        public void setSubmissionReason(String submissionReason) { this.submissionReason = submissionReason; }
        public LocalDateTime getSubmittedAt() { return submittedAt; }
        public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
        public Integer getMaxWarnings() { return maxWarnings; }
        public void setMaxWarnings(Integer maxWarnings) { this.maxWarnings = maxWarnings; }
        public String getSubmissionSummaryMessage() { return submissionSummaryMessage; }
        public void setSubmissionSummaryMessage(String submissionSummaryMessage) { this.submissionSummaryMessage = submissionSummaryMessage; }
        public List<ViolationCountItem> getViolationBreakdown() { return violationBreakdown; }
        public void setViolationBreakdown(List<ViolationCountItem> violationBreakdown) { this.violationBreakdown = violationBreakdown; }
        public List<ViolationTimelineItem> getViolationTimeline() { return violationTimeline; }
        public void setViolationTimeline(List<ViolationTimelineItem> violationTimeline) { this.violationTimeline = violationTimeline; }
        public Boolean getRequireSafeExamBrowser() { return requireSafeExamBrowser; }
        public void setRequireSafeExamBrowser(Boolean requireSafeExamBrowser) { this.requireSafeExamBrowser = requireSafeExamBrowser; }
        public Boolean getSebVerified() { return sebVerified; }
        public void setSebVerified(Boolean sebVerified) { this.sebVerified = sebVerified; }
        public String getSebMode() { return sebMode; }
        public void setSebMode(String sebMode) { this.sebMode = sebMode; }
        public Integer getBatteryStartPercent() { return batteryStartPercent; }
        public void setBatteryStartPercent(Integer batteryStartPercent) { this.batteryStartPercent = batteryStartPercent; }
        public Integer getBatteryEndPercent() { return batteryEndPercent; }
        public void setBatteryEndPercent(Integer batteryEndPercent) { this.batteryEndPercent = batteryEndPercent; }
        public Integer getBatteryLastPercent() { return batteryLastPercent; }
        public void setBatteryLastPercent(Integer batteryLastPercent) { this.batteryLastPercent = batteryLastPercent; }
        public Boolean getBatteryCharging() { return batteryCharging; }
        public void setBatteryCharging(Boolean batteryCharging) { this.batteryCharging = batteryCharging; }
        public Integer getConnectionInterruptionsCount() { return connectionInterruptionsCount; }
        public void setConnectionInterruptionsCount(Integer connectionInterruptionsCount) { this.connectionInterruptionsCount = connectionInterruptionsCount; }
        public Integer getLastLatencyMs() { return lastLatencyMs; }
        public void setLastLatencyMs(Integer lastLatencyMs) { this.lastLatencyMs = lastLatencyMs; }
        public String getLastConnectionType() { return lastConnectionType; }
        public void setLastConnectionType(String lastConnectionType) { this.lastConnectionType = lastConnectionType; }
        public List<ExamQuestionItem> getQuestions() { return questions; }
        public void setQuestions(List<ExamQuestionItem> questions) { this.questions = questions; }
    }
}
