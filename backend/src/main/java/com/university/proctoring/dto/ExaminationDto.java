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
        private List<Long> questionIds;
        private List<Long> eligibleStudentIds;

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
        public List<Long> getQuestionIds() { return questionIds; }
        public void setQuestionIds(List<Long> questionIds) { this.questionIds = questionIds; }
        public List<Long> getEligibleStudentIds() { return eligibleStudentIds; }
        public void setEligibleStudentIds(List<Long> eligibleStudentIds) { this.eligibleStudentIds = eligibleStudentIds; }
    }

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
        private Integer assignedQuestionCount;
        private Integer eligibleStudentCount;
        private List<Long> questionIds;
        private List<Long> eligibleStudentIds;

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
        public Integer getAssignedQuestionCount() { return assignedQuestionCount; }
        public void setAssignedQuestionCount(Integer assignedQuestionCount) { this.assignedQuestionCount = assignedQuestionCount; }
        public Integer getEligibleStudentCount() { return eligibleStudentCount; }
        public void setEligibleStudentCount(Integer eligibleStudentCount) { this.eligibleStudentCount = eligibleStudentCount; }
        public List<Long> getQuestionIds() { return questionIds; }
        public void setQuestionIds(List<Long> questionIds) { this.questionIds = questionIds; }
        public List<Long> getEligibleStudentIds() { return eligibleStudentIds; }
        public void setEligibleStudentIds(List<Long> eligibleStudentIds) { this.eligibleStudentIds = eligibleStudentIds; }
    }
}
