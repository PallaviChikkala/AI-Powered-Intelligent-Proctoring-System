package com.university.proctoring.entity;

import com.university.proctoring.entity.enums.ExamStatus;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "examinations", indexes = {
    @Index(name = "idx_exam_status_time", columnList = "status, start_time, end_time")
})
public class Examination {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "exam_code", nullable = false, unique = true, length = 40)
    private String examCode;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(columnDefinition = "TEXT")
    private String instructions;

    @Column(name = "department_scope", nullable = false, length = 100)
    private String departmentScope = "ALL";

    @Column(name = "duration_minutes", nullable = false)
    private Integer durationMinutes;

    @Column(name = "total_marks", nullable = false)
    private Integer totalMarks;

    @Column(name = "passing_marks", nullable = false)
    private Integer passingMarks = 0;

    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalDateTime endTime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private ExamStatus status = ExamStatus.DRAFT;

    @Column(name = "require_id_verification", nullable = false)
    private Boolean requireIdVerification = true;

    @Column(name = "require_camera", nullable = false)
    private Boolean requireCamera = true;

    @Column(name = "require_microphone", nullable = false)
    private Boolean requireMicrophone = true;

    @Column(name = "require_screen_share", nullable = false)
    private Boolean requireScreenShare = true;

    @Column(length = 120)
    private String subject;

    @Column(name = "tab_switch_policy", nullable = false, length = 24)
    private String tabSwitchPolicy = "AUTO_SUBMIT";

    @Column(name = "max_tab_switches", nullable = false)
    private Integer maxTabSwitches = 3;

    @Column(name = "block_on_screen_share_stop", nullable = false)
    private Boolean blockOnScreenShareStop = true;

    @Column(name = "release_results_automatically", nullable = false)
    private Boolean releaseResultsAutomatically = false;

    /**
     * Passive legacy column mapping kept strictly defaulted to false so MySQL strict mode
     * never rejects examination inserts after SEB removal. NEXA does not require or run SEB.
     */
    @Column(name = "require_safe_exam_browser", nullable = false, columnDefinition = "BOOLEAN NOT NULL DEFAULT FALSE")
    private Boolean requireSafeExamBrowser = false;

    @Lob
    @Column(name = "eligibility_filter_json", columnDefinition = "TEXT")
    private String eligibilityFilterJson;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_admin_id")
    private Admin createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.requireSafeExamBrowser == null) {
            this.requireSafeExamBrowser = false;
        }
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        if (this.requireSafeExamBrowser == null) {
            this.requireSafeExamBrowser = false;
        }
        this.updatedAt = LocalDateTime.now();
    }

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
    public Boolean getRequireSafeExamBrowser() { return Boolean.TRUE.equals(requireSafeExamBrowser); }
    public void setRequireSafeExamBrowser(Boolean ignored) { this.requireSafeExamBrowser = false; }
    public String getEligibilityFilterJson() { return eligibilityFilterJson; }
    public void setEligibilityFilterJson(String eligibilityFilterJson) { this.eligibilityFilterJson = eligibilityFilterJson; }
    public Admin getCreatedBy() { return createdBy; }
    public void setCreatedBy(Admin createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
