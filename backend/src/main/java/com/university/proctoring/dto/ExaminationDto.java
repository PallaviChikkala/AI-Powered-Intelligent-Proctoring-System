package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.ExamStatus;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.List;

public class ExaminationDto {

    public static class CreateOrUpdateRequest {
        @NotBlank(message = "Exam code is required")
        private String examCode;
        @NotBlank(message = "Title is required")
        private String title;
        private String description;
        private String instructions;
        private String departmentScope = "ALL";
        @NotNull @Min(5) @Max(480)
        private Integer durationMinutes;
        @NotNull @Min(1)
        private Integer totalMarks;
        @Min(0)
        private Integer passingMarks = 0;
        @NotNull(message = "Start time is required")
        private LocalDateTime startTime;
        @NotNull(message = "End time is required")
        private LocalDateTime endTime;
        private ExamStatus status = ExamStatus.DRAFT;
        private Boolean requireIdVerification = true;
        private Boolean requireCamera = true;
        private Boolean requireMicrophone = true;
        private Boolean requireScreenShare = true;
        private String subject;
        private String tabSwitchPolicy = "WARN";
        @Min(1) @Max(50)
        private Integer maxTabSwitches = 3;
        private Boolean blockOnScreenShareStop = true;
        private Boolean releaseResultsAutomatically = false;
        private Boolean requireSafeExamBrowser = false;
        private String eligibilityFilterJson;
        private List<Long> questionIds;
        private List<Long> eligibleStudentIds;
        private Boolean confirmShortenEndTime = false;
        private Long attemptId;
        private String attemptStatus;
        private LocalDateTime submittedAt;
        private String submissionReason;
        private LocalDateTime serverNow;

        public String getExamCode() { return examCode; }
        public void setExamCode(String examCode) { this.examCode = examCode; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getInstructions() { return instructions; }
        public void setInstructions(String instructions) { this.instructions = instructions; }
        public String getDepartmentScope() { return departmentScope; }
        public void setDepartmentScope(String departmentScope) { this.departmentScope = departmentScope; }
        public Integer getDurationMinutes() { return durationMinutes; }
        public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }
        public Integer getTotalMarks() { return totalMarks; }
        public void setTotalMarks(Integer totalMarks) { this.totalMarks = totalMarks; }
        public Integer getPassingMarks() { return passingMarks; }
        public void setPassingMarks(Integer passingMarks) { this.passingMarks = passingMarks; }
        public LocalDateTime getStartTime() { return startTime; }
        public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
        public LocalDateTime getEndTime() { return endTime; }
        public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
        public ExamStatus getStatus() { return status; }
        public void setStatus(ExamStatus status) { this.status = status; }
        public Boolean getRequireIdVerification() { return requireIdVerification; }
        public void setRequireIdVerification(Boolean requireIdVerification) { this.requireIdVerification = requireIdVerification; }
        public Boolean getRequireCamera() { return requireCamera; }
        public void setRequireCamera(Boolean requireCamera) { this.requireCamera = requireCamera; }
        public Boolean getRequireMicrophone() { return requireMicrophone; }
        public void setRequireMicrophone(Boolean requireMicrophone) { this.requireMicrophone = requireMicrophone; }
        public Boolean getRequireScreenShare() { return requireScreenShare; }
        public void setRequireScreenShare(Boolean requireScreenShare) { this.requireScreenShare = requireScreenShare; }
        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public String getTabSwitchPolicy() { return tabSwitchPolicy; }
        public void setTabSwitchPolicy(String tabSwitchPolicy) { this.tabSwitchPolicy = tabSwitchPolicy; }
        public Integer getMaxTabSwitches() { return maxTabSwitches; }
        public void setMaxTabSwitches(Integer maxTabSwitches) { this.maxTabSwitches = maxTabSwitches; }
        public Boolean getBlockOnScreenShareStop() { return blockOnScreenShareStop; }
        public void setBlockOnScreenShareStop(Boolean blockOnScreenShareStop) { this.blockOnScreenShareStop = blockOnScreenShareStop; }
        public Boolean getReleaseResultsAutomatically() { return releaseResultsAutomatically; }
        public void setReleaseResultsAutomatically(Boolean releaseResultsAutomatically) { this.releaseResultsAutomatically = releaseResultsAutomatically; }
        public Boolean getRequireSafeExamBrowser() { return requireSafeExamBrowser; }
        public void setRequireSafeExamBrowser(Boolean requireSafeExamBrowser) { this.requireSafeExamBrowser = requireSafeExamBrowser; }
        public String getEligibilityFilterJson() { return eligibilityFilterJson; }
        public void setEligibilityFilterJson(String eligibilityFilterJson) { this.eligibilityFilterJson = eligibilityFilterJson; }
        public List<Long> getQuestionIds() { return questionIds; }
        public void setQuestionIds(List<Long> questionIds) { this.questionIds = questionIds; }
        public List<Long> getEligibleStudentIds() { return eligibleStudentIds; }
        public void setEligibleStudentIds(List<Long> eligibleStudentIds) { this.eligibleStudentIds = eligibleStudentIds; }
        public Boolean getConfirmShortenEndTime() { return confirmShortenEndTime; }
        public void setConfirmShortenEndTime(Boolean confirmShortenEndTime) { this.confirmShortenEndTime = confirmShortenEndTime; }
    }

    public record DeleteAllRequest(
        @NotBlank(message = "Officer account password is required") String password
    ) {}

    public static class Response {
        private Long id;
        private String examCode;
        private String title;
        private String description;
        private String instructions;
        private String departmentScope;
        private Integer durationMinutes;
        private Integer totalMarks;
        private Integer passingMarks;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private ExamStatus status;
        private Boolean requireIdVerification;
        private Boolean requireCamera;
        private Boolean requireMicrophone;
        private Boolean requireScreenShare;
        private String subject;
        private String tabSwitchPolicy;
        private Integer maxTabSwitches;
        private Boolean blockOnScreenShareStop;
        private Boolean releaseResultsAutomatically;
        private Boolean requireSafeExamBrowser;
        private String eligibilityFilterJson;
        private Integer assignedQuestionCount;
        private Integer eligibleStudentCount;
        private List<Long> questionIds;
        private List<Long> eligibleStudentIds;
        private Long attemptId;
        private String attemptStatus;
        private LocalDateTime submittedAt;
        private String submissionReason;
        private LocalDateTime serverNow;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getExamCode() { return examCode; }
        public void setExamCode(String examCode) { this.examCode = examCode; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public String getInstructions() { return instructions; }
        public void setInstructions(String instructions) { this.instructions = instructions; }
        public String getDepartmentScope() { return departmentScope; }
        public void setDepartmentScope(String departmentScope) { this.departmentScope = departmentScope; }
        public Integer getDurationMinutes() { return durationMinutes; }
        public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }
        public Integer getTotalMarks() { return totalMarks; }
        public void setTotalMarks(Integer totalMarks) { this.totalMarks = totalMarks; }
        public Integer getPassingMarks() { return passingMarks; }
        public void setPassingMarks(Integer passingMarks) { this.passingMarks = passingMarks; }
        public LocalDateTime getStartTime() { return startTime; }
        public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
        public LocalDateTime getEndTime() { return endTime; }
        public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
        public ExamStatus getStatus() { return status; }
        public void setStatus(ExamStatus status) { this.status = status; }
        public Boolean getRequireIdVerification() { return requireIdVerification; }
        public void setRequireIdVerification(Boolean requireIdVerification) { this.requireIdVerification = requireIdVerification; }
        public Boolean getRequireCamera() { return requireCamera; }
        public void setRequireCamera(Boolean requireCamera) { this.requireCamera = requireCamera; }
        public Boolean getRequireMicrophone() { return requireMicrophone; }
        public void setRequireMicrophone(Boolean requireMicrophone) { this.requireMicrophone = requireMicrophone; }
        public Boolean getRequireScreenShare() { return requireScreenShare; }
        public void setRequireScreenShare(Boolean requireScreenShare) { this.requireScreenShare = requireScreenShare; }
        public String getSubject() { return subject; }
        public void setSubject(String subject) { this.subject = subject; }
        public String getTabSwitchPolicy() { return tabSwitchPolicy; }
        public void setTabSwitchPolicy(String tabSwitchPolicy) { this.tabSwitchPolicy = tabSwitchPolicy; }
        public Integer getMaxTabSwitches() { return maxTabSwitches; }
        public void setMaxTabSwitches(Integer maxTabSwitches) { this.maxTabSwitches = maxTabSwitches; }
        public Boolean getBlockOnScreenShareStop() { return blockOnScreenShareStop; }
        public void setBlockOnScreenShareStop(Boolean blockOnScreenShareStop) { this.blockOnScreenShareStop = blockOnScreenShareStop; }
        public Boolean getReleaseResultsAutomatically() { return releaseResultsAutomatically; }
        public void setReleaseResultsAutomatically(Boolean releaseResultsAutomatically) { this.releaseResultsAutomatically = releaseResultsAutomatically; }
        public Boolean getRequireSafeExamBrowser() { return requireSafeExamBrowser; }
        public void setRequireSafeExamBrowser(Boolean requireSafeExamBrowser) { this.requireSafeExamBrowser = requireSafeExamBrowser; }
        public String getEligibilityFilterJson() { return eligibilityFilterJson; }
        public void setEligibilityFilterJson(String eligibilityFilterJson) { this.eligibilityFilterJson = eligibilityFilterJson; }
        public Integer getAssignedQuestionCount() { return assignedQuestionCount; }
        public void setAssignedQuestionCount(Integer assignedQuestionCount) { this.assignedQuestionCount = assignedQuestionCount; }
        public Integer getEligibleStudentCount() { return eligibleStudentCount; }
        public void setEligibleStudentCount(Integer eligibleStudentCount) { this.eligibleStudentCount = eligibleStudentCount; }
        public List<Long> getQuestionIds() { return questionIds; }
        public void setQuestionIds(List<Long> questionIds) { this.questionIds = questionIds; }
        public List<Long> getEligibleStudentIds() { return eligibleStudentIds; }
        public void setEligibleStudentIds(List<Long> eligibleStudentIds) { this.eligibleStudentIds = eligibleStudentIds; }
        public Long getAttemptId() { return attemptId; }
        public void setAttemptId(Long attemptId) { this.attemptId = attemptId; }
        public String getAttemptStatus() { return attemptStatus; }
        public void setAttemptStatus(String attemptStatus) { this.attemptStatus = attemptStatus; }
        public LocalDateTime getSubmittedAt() { return submittedAt; }
        public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
        public String getSubmissionReason() { return submissionReason; }
        public void setSubmissionReason(String submissionReason) { this.submissionReason = submissionReason; }
        public LocalDateTime getServerNow() { return serverNow; }
        public void setServerNow(LocalDateTime serverNow) { this.serverNow = serverNow; }
    }
}
