package com.university.proctoring.dto;

import java.util.List;
import java.util.Map;

public class DashboardDto {

    public static class AdminSummary {
        private long totalStudents;
        private long totalExaminations;
        private long upcomingExaminations;
        private long activeExaminations;
        private long completedExaminations;
        private long totalAttempts;
        private long totalFlaggedIncidents;
        private long pendingViolationReviews;
        private List<Map<String, Object>> participationStats;
        private List<Map<String, Object>> performanceByDepartment;
        private List<ExaminationDto.Response> upcomingSchedule;
        private List<ViolationDto.Response> recentIncidents;

        public long getTotalStudents() { return totalStudents; }
        public void setTotalStudents(long totalStudents) { this.totalStudents = totalStudents; }
        public long getTotalExaminations() { return totalExaminations; }
        public void setTotalExaminations(long totalExaminations) { this.totalExaminations = totalExaminations; }
        public long getUpcomingExaminations() { return upcomingExaminations; }
        public void setUpcomingExaminations(long upcomingExaminations) { this.upcomingExaminations = upcomingExaminations; }
        public long getActiveExaminations() { return activeExaminations; }
        public void setActiveExaminations(long activeExaminations) { this.activeExaminations = activeExaminations; }
        public long getCompletedExaminations() { return completedExaminations; }
        public void setCompletedExaminations(long completedExaminations) { this.completedExaminations = completedExaminations; }
        public long getTotalAttempts() { return totalAttempts; }
        public void setTotalAttempts(long totalAttempts) { this.totalAttempts = totalAttempts; }
        public long getTotalFlaggedIncidents() { return totalFlaggedIncidents; }
        public void setTotalFlaggedIncidents(long totalFlaggedIncidents) { this.totalFlaggedIncidents = totalFlaggedIncidents; }
        public long getPendingViolationReviews() { return pendingViolationReviews; }
        public void setPendingViolationReviews(long pendingViolationReviews) { this.pendingViolationReviews = pendingViolationReviews; }
        public List<Map<String, Object>> getParticipationStats() { return participationStats; }
        public void setParticipationStats(List<Map<String, Object>> participationStats) { this.participationStats = participationStats; }
        public List<Map<String, Object>> getPerformanceByDepartment() { return performanceByDepartment; }
        public void setPerformanceByDepartment(List<Map<String, Object>> performanceByDepartment) { this.performanceByDepartment = performanceByDepartment; }
        public List<ExaminationDto.Response> getUpcomingSchedule() { return upcomingSchedule; }
        public void setUpcomingSchedule(List<ExaminationDto.Response> upcomingSchedule) { this.upcomingSchedule = upcomingSchedule; }
        public List<ViolationDto.Response> getRecentIncidents() { return recentIncidents; }
        public void setRecentIncidents(List<ViolationDto.Response> recentIncidents) { this.recentIncidents = recentIncidents; }
    }

    public static class StudentSummary {
        private StudentDto.Response student;
        private IdVerificationDto.Response latestIdVerification;
        private List<ExaminationDto.Response> activeExaminations;
        private List<ExaminationDto.Response> upcomingExaminations;
        private List<ExaminationDto.Response> completedExaminations;
        private List<ResultDto.Response> recentResults;
        private List<NotificationDto.Response> notifications;

        public StudentDto.Response getStudent() { return student; }
        public void setStudent(StudentDto.Response student) { this.student = student; }
        public IdVerificationDto.Response getLatestIdVerification() { return latestIdVerification; }
        public void setLatestIdVerification(IdVerificationDto.Response latestIdVerification) { this.latestIdVerification = latestIdVerification; }
        public List<ExaminationDto.Response> getActiveExaminations() { return activeExaminations; }
        public void setActiveExaminations(List<ExaminationDto.Response> activeExaminations) { this.activeExaminations = activeExaminations; }
        public List<ExaminationDto.Response> getUpcomingExaminations() { return upcomingExaminations; }
        public void setUpcomingExaminations(List<ExaminationDto.Response> upcomingExaminations) { this.upcomingExaminations = upcomingExaminations; }
        public List<ExaminationDto.Response> getCompletedExaminations() { return completedExaminations; }
        public void setCompletedExaminations(List<ExaminationDto.Response> completedExaminations) { this.completedExaminations = completedExaminations; }
        public List<ResultDto.Response> getRecentResults() { return recentResults; }
        public void setRecentResults(List<ResultDto.Response> recentResults) { this.recentResults = recentResults; }
        public List<NotificationDto.Response> getNotifications() { return notifications; }
        public void setNotifications(List<NotificationDto.Response> notifications) { this.notifications = notifications; }
    }
}
