package com.university.proctoring.entity;

import com.university.proctoring.entity.enums.MasterSheetValidationStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "master_sheet_records", indexes = {
    @Index(name = "idx_ms_record_batch", columnList = "batch_id"),
    @Index(name = "idx_ms_record_email", columnList = "email"),
    @Index(name = "idx_ms_record_code", columnList = "student_code"),
    @Index(name = "idx_ms_batch_email_code", columnList = "batch_id, email, student_code")
})
public class MasterSheetRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "batch_id", nullable = false)
    private MasterSheetBatch batch;

    @Column(name = "sheet_row_number", nullable = false)
    private Integer rowNumber;

    @Column(name = "serial_number", length = 32)
    private String serialNumber;

    @Column(name = "full_name", length = 120)
    private String fullName;

    @Column(name = "student_code", length = 64)
    private String studentCode;

    @Column(name = "email", length = 160)
    private String email;

    @Column(name = "college_email", length = 160)
    private String collegeEmail;

    @Column(name = "personal_email", length = 160)
    private String personalEmail;

    @Column(name = "phone", length = 32)
    private String phone;

    @Column(name = "department", length = 100)
    private String department;

    @Column(name = "branch", length = 100)
    private String branch;

    @Column(name = "year_of_study")
    private Integer yearOfStudy;

    @Column(name = "cgpa", precision = 5, scale = 2)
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

    @Column(name = "gender", length = 24)
    private String gender;

    @Column(name = "pwd", nullable = false)
    private Boolean pwd = false;

    @Lob
    @Column(name = "extra_attributes_json", columnDefinition = "LONGTEXT")
    private String extraAttributesJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "validation_status", nullable = false, length = 20)
    private MasterSheetValidationStatus validationStatus = MasterSheetValidationStatus.VALID;

    @Column(name = "validation_message", length = 1000)
    private String validationMessage;

    @Column(name = "linked_student_id")
    private Long linkedStudentId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public MasterSheetBatch getBatch() { return batch; }
    public void setBatch(MasterSheetBatch batch) { this.batch = batch; }
    public Integer getRowNumber() { return rowNumber; }
    public void setRowNumber(Integer rowNumber) { this.rowNumber = rowNumber; }
    public String getSerialNumber() { return serialNumber; }
    public void setSerialNumber(String serialNumber) { this.serialNumber = serialNumber; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getStudentCode() { return studentCode; }
    public void setStudentCode(String studentCode) { this.studentCode = studentCode; }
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
    public String getExtraAttributesJson() { return extraAttributesJson; }
    public void setExtraAttributesJson(String extraAttributesJson) { this.extraAttributesJson = extraAttributesJson; }
    public MasterSheetValidationStatus getValidationStatus() { return validationStatus; }
    public void setValidationStatus(MasterSheetValidationStatus validationStatus) { this.validationStatus = validationStatus; }
    public String getValidationMessage() { return validationMessage; }
    public void setValidationMessage(String validationMessage) { this.validationMessage = validationMessage; }
    public Long getLinkedStudentId() { return linkedStudentId; }
    public void setLinkedStudentId(Long linkedStudentId) { this.linkedStudentId = linkedStudentId; }
}
