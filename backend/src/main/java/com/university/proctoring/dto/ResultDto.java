package com.university.proctoring.dto;

import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.PublicationStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public class ResultDto {

    public static class Response {
        private Long id;
        private Long attemptId;
        private Long examinationId;
        private String examCode;
        private String examinationTitle;
        private Long studentId;
        private String studentCode;
        private String studentName;
        private String department;
        private String branch;
        private AttemptStatus attemptStatus;
        private Integer totalQuestions;
        private Integer answeredQuestions;
        private Integer correctAnswers;
        private Integer obtainedMarks;
        private Integer totalMarks;
        private BigDecimal percentage;
        private Boolean passed;
        private PublicationStatus publicationStatus;
        private LocalDateTime publishedAt;
        private LocalDateTime evaluatedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getAttemptId() { return attemptId; }
        public void setAttemptId(Long attemptId) { this.attemptId = attemptId; }
        public Long getExaminationId() { return examinationId; }
        public void setExaminationId(Long examinationId) { this.examinationId = examinationId; }
        public String getExamCode() { return examCode; }
        public void setExamCode(String examCode) { this.examCode = examCode; }
        public String getExaminationTitle() { return examinationTitle; }
        public void setExaminationTitle(String examinationTitle) { this.examinationTitle = examinationTitle; }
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
        public AttemptStatus getAttemptStatus() { return attemptStatus; }
        public void setAttemptStatus(AttemptStatus attemptStatus) { this.attemptStatus = attemptStatus; }
        public Integer getTotalQuestions() { return totalQuestions; }
        public void setTotalQuestions(Integer totalQuestions) { this.totalQuestions = totalQuestions; }
        public Integer getAnsweredQuestions() { return answeredQuestions; }
        public void setAnsweredQuestions(Integer answeredQuestions) { this.answeredQuestions = answeredQuestions; }
        public Integer getCorrectAnswers() { return correctAnswers; }
        public void setCorrectAnswers(Integer correctAnswers) { this.correctAnswers = correctAnswers; }
        public Integer getObtainedMarks() { return obtainedMarks; }
        public void setObtainedMarks(Integer obtainedMarks) { this.obtainedMarks = obtainedMarks; }
        public Integer getTotalMarks() { return totalMarks; }
        public void setTotalMarks(Integer totalMarks) { this.totalMarks = totalMarks; }
        public BigDecimal getPercentage() { return percentage; }
        public void setPercentage(BigDecimal percentage) { this.percentage = percentage; }
        public Boolean getPassed() { return passed; }
        public void setPassed(Boolean passed) { this.passed = passed; }
        public PublicationStatus getPublicationStatus() { return publicationStatus; }
        public void setPublicationStatus(PublicationStatus publicationStatus) { this.publicationStatus = publicationStatus; }
        public LocalDateTime getPublishedAt() { return publishedAt; }
        public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }
        public LocalDateTime getEvaluatedAt() { return evaluatedAt; }
        public void setEvaluatedAt(LocalDateTime evaluatedAt) { this.evaluatedAt = evaluatedAt; }
    }
}
