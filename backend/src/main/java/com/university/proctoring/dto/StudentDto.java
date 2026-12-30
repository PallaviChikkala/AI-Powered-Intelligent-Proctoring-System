package com.university.proctoring.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

public class StudentDto {

    public static class CreateOrUpdateRequest {
        @NotBlank(message = "Student code is required")
        @Size(max = 64)
        private String studentCode;

        @Size(max = 32)
        private String serialNumber;

        @NotBlank(message = "Full name is required")
        @Size(max = 120)
        private String fullName;

        @NotBlank(message = "Email is required")
        @Email(message = "Invalid institutional email")
        @Size(max = 160)
        private String email;
        private String collegeEmail;
        private String personalEmail;

        @Size(max = 24)
        private String phone;

        @Size(max = 100)
        private String department;

        @Size(max = 100)
        private String branch;

        @Min(1) @Max(6)
        private Integer yearOfStudy;

        @DecimalMin("0.00") @DecimalMax("100.00")
        private BigDecimal cgpa;

        @Min(0)
        private Integer activeBacklogs;

        @Size(max = 255)
        private String backlogsHistory;

        @Size(max = 64)
        private String graduationBatch;

        @Size(max = 32)
        private String tenthScore;

        @Size(max = 32)
        private String twelfthScore;

        private String gender;

        private Boolean pwd = false;

        private Boolean active = true;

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
        public String getGender() { return gender; }
        public void setGender(String gender) { this.gender = gender; }
        public Boolean getPwd() { return pwd; }
        public void setPwd(Boolean pwd) { this.pwd = pwd; }
        public Boolean getActive() { return active; }
        public void setActive(Boolean active) { this.active = active; }
    }

    public static class Response {
        private Long id;
        private String studentCode;
        private String serialNumber;
        private String fullName;
        private String email;
        private String collegeEmail;
        private String personalEmail;
        private String phone;
        private String department;
        private String branch;
        private Integer yearOfStudy;
        private BigDecimal cgpa;
        private Integer activeBacklogs;
        private String backlogsHistory;
        private String graduationBatch;
        private String tenthScore;
        private String twelfthScore;
        private String gender;
        private Boolean pwd;
        private Map<String, String> extraAttributes;
        private Long masterSheetBatchId;
        private Boolean masterSheetAuthorized;
        private Boolean active;
        private String latestIdVerificationStatus;
        private LocalDateTime createdAt;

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
        public String getGender() { return gender; }
        public void setGender(String gender) { this.gender = gender; }
        public Boolean getPwd() { return pwd; }
        public void setPwd(Boolean pwd) { this.pwd = pwd; }
        public Map<String, String> getExtraAttributes() { return extraAttributes; }
        public void setExtraAttributes(Map<String, String> extraAttributes) { this.extraAttributes = extraAttributes; }
        public Long getMasterSheetBatchId() { return masterSheetBatchId; }
        public void setMasterSheetBatchId(Long masterSheetBatchId) { this.masterSheetBatchId = masterSheetBatchId; }
        public Boolean getMasterSheetAuthorized() { return masterSheetAuthorized; }
        public void setMasterSheetAuthorized(Boolean masterSheetAuthorized) { this.masterSheetAuthorized = masterSheetAuthorized; }
        public Boolean getActive() { return active; }
        public void setActive(Boolean active) { this.active = active; }
        public String getLatestIdVerificationStatus() { return latestIdVerificationStatus; }
        public void setLatestIdVerificationStatus(String latestIdVerificationStatus) { this.latestIdVerificationStatus = latestIdVerificationStatus; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    }
}
