package com.university.proctoring.service;

import com.university.proctoring.dto.DashboardDto;
import com.university.proctoring.dto.ExaminationDto;
import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.ReviewStatus;
import com.university.proctoring.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class DashboardService {

    private final StudentRepository studentRepository;
    private final ExaminationRepository examinationRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final ViolationRepository violationRepository;
    private final StudentService studentService;
    private final IdVerificationService idVerificationService;
    private final ExaminationService examinationService;
    private final ResultService resultService;
    private final NotificationService notificationService;
    private final ViolationService violationService;
    private final MasterSheetAuthorizationService masterSheetAuthorizationService;

    public DashboardService(
            StudentRepository studentRepository,
            ExaminationRepository examinationRepository,
            ExamAttemptRepository examAttemptRepository,
            ViolationRepository violationRepository,
            StudentService studentService,
            IdVerificationService idVerificationService,
            ExaminationService examinationService,
            ResultService resultService,
            NotificationService notificationService,
            ViolationService violationService,
            MasterSheetAuthorizationService masterSheetAuthorizationService
    ) {
        this.studentRepository = studentRepository;
        this.examinationRepository = examinationRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.violationRepository = violationRepository;
        this.studentService = studentService;
        this.idVerificationService = idVerificationService;
        this.examinationService = examinationService;
        this.resultService = resultService;
        this.notificationService = notificationService;
        this.violationService = violationService;
        this.masterSheetAuthorizationService = masterSheetAuthorizationService;
    }

    @Transactional(readOnly = true)
    public DashboardDto.AdminSummary getAdminSummary() {
        DashboardDto.AdminSummary summary = new DashboardDto.AdminSummary();
        summary.setTotalStudents(masterSheetAuthorizationService.countAuthorizedActiveStudents());
        summary.setTotalExaminations(examinationRepository.count());
        summary.setUpcomingExaminations(examinationRepository.countByStatus(ExamStatus.SCHEDULED)
                + examinationRepository.countByStatus(ExamStatus.PUBLISHED));
        summary.setActiveExaminations(examinationRepository.countByStatus(ExamStatus.ACTIVE));
        summary.setCompletedExaminations(examinationRepository.countByStatus(ExamStatus.CLOSED)
                + examinationRepository.countByStatus(ExamStatus.COMPLETED)
                + examinationRepository.countByStatus(ExamStatus.EXPIRED));
        summary.setTotalAttempts(examAttemptRepository.count());
        List<com.university.proctoring.dto.ViolationDto.Response> activePendingQueue =
                violationService.search(null, null, ReviewStatus.PENDING_REVIEW, null, null, Boolean.FALSE);
        summary.setTotalFlaggedIncidents(
                violationService.search(null, null, null, null, null, null).size()
        );
        summary.setPendingViolationReviews(activePendingQueue.size());

        List<ExaminationDto.Response> allExams = examinationService.listAll();
        summary.setUpcomingSchedule(allExams.stream()
                .filter(e -> e.getStatus() == ExamStatus.SCHEDULED
                        || e.getStatus() == ExamStatus.PUBLISHED
                        || e.getStatus() == ExamStatus.ACTIVE)
                .limit(5)
                .toList());

        List<Map<String, Object>> participationStats = new ArrayList<>();
        for (ExaminationDto.Response exam : allExams.stream().limit(6).toList()) {
            long attemptsCount = examAttemptRepository.findByExaminationIdOrderByStartedAtDesc(exam.getId()).size();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("examCode", exam.getExamCode());
            row.put("title", exam.getTitle());
            row.put("attempts", attemptsCount);
            row.put("eligible", exam.getEligibleStudentCount() != null && exam.getEligibleStudentCount() > 0
                    ? exam.getEligibleStudentCount() : summary.getTotalStudents());
            participationStats.add(row);
        }
        summary.setParticipationStats(participationStats);

        List<ResultDto.Response> allResults = resultService.getAll(null);
        Map<String, List<Double>> byBranch = new LinkedHashMap<>();
        for (ResultDto.Response r : allResults) {
            String key = r.getBranch() != null ? r.getBranch() : r.getDepartment();
            byBranch.computeIfAbsent(key, k -> new ArrayList<>()).add(r.getPercentage().doubleValue());
        }
        List<Map<String, Object>> perfStats = new ArrayList<>();
        for (Map.Entry<String, List<Double>> entry : byBranch.entrySet()) {
            double avg = entry.getValue().stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("branch", entry.getKey());
            row.put("averagePercentage", Math.round(avg * 100.0) / 100.0);
            row.put("assessments", entry.getValue().size());
            perfStats.add(row);
        }
        summary.setPerformanceByDepartment(perfStats);
        summary.setRecentIncidents(
                activePendingQueue.stream().limit(5).toList()
        );
        return summary;
    }

    @Transactional(readOnly = true)
    public DashboardDto.StudentSummary getStudentSummary(Long studentId) {
        DashboardDto.StudentSummary summary = new DashboardDto.StudentSummary();
        summary.setStudent(studentService.getById(studentId));
        summary.setLatestIdVerification(idVerificationService.getLatestForStudent(studentId));

        List<ExaminationDto.Response> studentExams = examinationService.listForStudent(studentId);
        java.util.Set<String> finalizedAttemptStatuses = java.util.Set.of("SUBMITTED", "AUTO_SUBMITTED", "TERMINATED", "EXPIRED");
        summary.setActiveExaminations(studentExams.stream()
                .filter(e -> e.getStatus() == ExamStatus.ACTIVE
                        && (e.getAttemptStatus() == null || !finalizedAttemptStatuses.contains(e.getAttemptStatus().toUpperCase())))
                .toList());
        summary.setUpcomingExaminations(studentExams.stream()
                .filter(e -> (e.getStatus() == ExamStatus.SCHEDULED || e.getStatus() == ExamStatus.PUBLISHED)
                        && (e.getAttemptStatus() == null || !finalizedAttemptStatuses.contains(e.getAttemptStatus().toUpperCase())))
                .toList());
        summary.setCompletedExaminations(studentExams.stream()
                .filter(e -> e.getStatus() == ExamStatus.CLOSED
                        || e.getStatus() == ExamStatus.COMPLETED
                        || e.getStatus() == ExamStatus.EXPIRED
                        || (e.getAttemptStatus() != null && finalizedAttemptStatuses.contains(e.getAttemptStatus().toUpperCase())))
                .toList());

        summary.setRecentResults(resultService.getByStudent(studentId));
        summary.setNotifications(notificationService.getForStudent(studentId));
        return summary;
    }
}
