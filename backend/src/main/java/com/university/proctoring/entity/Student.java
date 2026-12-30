package com.university.proctoring.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "students", indexes = {
    @Index(name = "idx_students_dept_year", columnList = "department, year_of_study"),
    @Index(name = "idx_students_active", columnList = "active")
})
public class Student {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "student_code", nullable = false, unique = true, length = 64)
    private String studentCode;

    @Column(name = "serial_number", length = 32)
    private String serialNumber;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(nullable = false, unique = true, length = 160)
    private String email;

    @Column(name = "college_email", length = 160)
    private String collegeEmail;

    @Column(name = "personal_email", length = 160)
    private String personalEmail;

    @Column(length = 24)
    private String phone;

    @Column(length = 100)
    private String department;

    @Column(length = 100)
    private String branch;

    @Column(name = "year_of_study")
    private Integer yearOfStudy;

    @Column(precision = 5, scale = 2)
    private BigDecimal cgpa;

    @Column(name = "active_backlogs")
    private Integer activeBacklogs;

    @Column(name = "backlogs_history", length = 255)
    private String backlogsHistory;

    @Column(name = "graduation_batch", length = 64)
    private String graduationBatch;

    @Column(name = "tenth_score", length = 32)
    private String tenthScore;

    @Column(name = "twelfth_score", length = 32)
    private String twelfthScore;

    @Lob
    @Column(name = "extra_attributes_json", columnDefinition = "LONGTEXT")
    private String extraAttributesJson;

    @Column(nullable = false)
    private Boolean active = true;

    @Column(name = "profile_photo_url", length = 512)
    private String profilePhotoUrl;

    @Column(name = "role_code", nullable = false, length = 32)
    private String roleCode = "ROLE_STUDENT";

    @Column(name = "gender", length = 24)
    private String gender = "Unspecified";

    @Column(name = "pwd", nullable = false)
    private Boolean pwd = false;

    @Column(name = "master_sheet_batch_id")
    private Long masterSheetBatchId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getStudentCode() { return studentCode; }
    public void setStudentCode(String studentCode) { this.studentCode = studentCode; }
    public String getSerialNumber() { return serialNumber; }
    public void setSerialNumber(String serialNumber) { this.serialNumber = serialNumber; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getCollegeEmail() { return collegeEmail; }
    public void setCollegeEmail(String collegeEmail) { this.collegeEmail = collegeEmail; }
    public String getPersonalEmail() { return personalEmail; }
    public void setPersonalEmail(String personalEmail) { this.personalEmail = personalEmail; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }
    public String getBranch() { return branch; }
    public void setBranch(String branch) { this.branch = branch; }
    public Integer getYearOfStudy() { return yearOfStudy; }
    public void setYearOfStudy(Integer yearOfStudy) { this.yearOfStudy = yearOfStudy; }
    public BigDecimal getCgpa() { return cgpa; }
    public void setCgpa(BigDecimal cgpa) { this.cgpa = cgpa; }
    public Integer getActiveBacklogs() { return activeBacklogs; }
    public void setActiveBacklogs(Integer activeBacklogs) { this.activeBacklogs = activeBacklogs; }
    public String getBacklogsHistory() { return backlogsHistory; }
    public void setBacklogsHistory(String backlogsHistory) { this.backlogsHistory = backlogsHistory; }
    public String getGraduationBatch() { return graduationBatch; }
    public void setGraduationBatch(String graduationBatch) { this.graduationBatch = graduationBatch; }
    public String getTenthScore() { return tenthScore; }
    public void setTenthScore(String tenthScore) { this.tenthScore = tenthScore; }
    public String getTwelfthScore() { return twelfthScore; }
    public void setTwelfthScore(String twelfthScore) { this.twelfthScore = twelfthScore; }
    public String getExtraAttributesJson() { return extraAttributesJson; }
    public void setExtraAttributesJson(String extraAttributesJson) { this.extraAttributesJson = extraAttributesJson; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public String getProfilePhotoUrl() { return profilePhotoUrl; }
    public void setProfilePhotoUrl(String profilePhotoUrl) { this.profilePhotoUrl = profilePhotoUrl; }
    public String getRoleCode() { return roleCode; }
    public void setRoleCode(String roleCode) { this.roleCode = roleCode; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public Boolean getPwd() { return pwd; }
    public void setPwd(Boolean pwd) { this.pwd = pwd; }
    public Long getMasterSheetBatchId() { return masterSheetBatchId; }
    public void setMasterSheetBatchId(Long masterSheetBatchId) { this.masterSheetBatchId = masterSheetBatchId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
