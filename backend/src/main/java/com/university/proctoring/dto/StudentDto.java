package com.university.proctoring.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public class StudentDto {

    public static class CreateOrUpdateRequest {
        @NotBlank(message = "Student code is required")
        @Size(max = 32)
        private String studentCode;

        @NotBlank(message = "Full name is required")
        @Size(max = 120)
        private String fullName;

        @NotBlank(message = "Email is required")
        @Email(message = "Invalid institutional email")
        @Size(max = 160)
        private String email;

        @Size(max = 24)
        private String phone;

        @NotBlank(message = "Department is required")
        @Size(max = 100)
        private String department;

        @NotBlank(message = "Branch is required")
        @Size(max = 100)
        private String branch;

        @NotNull(message = "Year of study is required")
        @Min(1) @Max(6)
        private Integer yearOfStudy;

        @DecimalMin("0.00") @DecimalMax("10.00")
        private BigDecimal cgpa;

        private Boolean active = true;

        public String getStudentCode() { return studentCode; }
        public void setStudentCode(String studentCode) { this.studentCode = studentCode; }
        public String getFullName() { return fullName; }
        public void setFullName(String fullName) { this.fullName = fullName; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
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
        public Boolean getActive() { return active; }
        public void setActive(Boolean active) { this.active = active; }
    }

    public static class Response {
        private Long id;
        private String studentCode;
        private String fullName;
        private String email;
        private String phone;
        private String department;
        private String branch;
        private Integer yearOfStudy;
        private BigDecimal cgpa;
        private Boolean active;
        private String latestIdVerificationStatus;
        private LocalDateTime createdAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getStudentCode() { return studentCode; }
        public void setStudentCode(String studentCode) { this.studentCode = studentCode; }
        public String getFullName() { return fullName; }
        public void setFullName(String fullName) { this.fullName = fullName; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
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
        public Boolean getActive() { return active; }
        public void setActive(Boolean active) { this.active = active; }
        public String getLatestIdVerificationStatus() { return latestIdVerificationStatus; }
        public void setLatestIdVerificationStatus(String latestIdVerificationStatus) { this.latestIdVerificationStatus = latestIdVerificationStatus; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    }
}
