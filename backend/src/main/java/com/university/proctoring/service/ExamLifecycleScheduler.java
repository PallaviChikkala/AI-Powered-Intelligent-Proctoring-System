package com.university.proctoring.service;

import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.repository.ExaminationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Single authoritative server-side scheduler for automatic examination lifecycle transitions:
 *   SCHEDULED / PUBLISHED -> ACTIVE (Ongoing) when startTime is reached.
 *   ACTIVE / SCHEDULED / PUBLISHED -> COMPLETED when endTime (deadline) is reached,
 *     automatically submitting any ongoing student attempts and preserving saved answers.
 *
 * Runs both immediately upon backend startup (recovering missed transitions after restart)
 * and periodically every 5 seconds regardless of whether an officer is logged in.
 */
@Component
public class ExamLifecycleScheduler {

    private static final Logger log = LoggerFactory.getLogger(ExamLifecycleScheduler.class);

    private final ExaminationRepository examinationRepository;
    private final ExamAttemptService examAttemptService;
    private final ResultService resultService;

    public ExamLifecycleScheduler(
            ExaminationRepository examinationRepository,
            ExamAttemptService examAttemptService,
            ResultService resultService
    ) {
        this.examinationRepository = examinationRepository;
        this.examAttemptService = examAttemptService;
        this.resultService = resultService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        log.info("Running startup examination schedule reconciliation...");
        reconcileAllScheduledExaminations();
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void reconcileAllScheduledExaminations() {
        LocalDateTime now = LocalDateTime.now();

        // 1. Transition SCHEDULED/PUBLISHED exams whose startTime (or endTime) has been reached.
        List<Examination> readyOrPast = examinationRepository.findScheduledReadyToStartOrExpire(now);
        for (Examination exam : readyOrPast) {
            if (exam.getEndTime() != null && !now.isBefore(exam.getEndTime())) {
                exam.setStatus(ExamStatus.COMPLETED);
                examinationRepository.save(exam);
                int submitted = examAttemptService.autoSubmitInProgressForExam(exam.getId(), "DEADLINE_REACHED");
                log.info("Exam {} ({}) transitioned {} -> COMPLETED (missed deadline); auto-submitted {} attempt(s).",
                        exam.getId(), exam.getExamCode(), "SCHEDULED", submitted);
            } else if (exam.getStartTime() != null && !now.isBefore(exam.getStartTime())) {
                exam.setStatus(ExamStatus.ACTIVE);
                examinationRepository.save(exam);
                log.info("Exam {} ({}) automatically started (ACTIVE/Ongoing) at {}.",
                        exam.getId(), exam.getExamCode(), now);
            }
        }

        // 2. Close ACTIVE (Ongoing) exams whose deadline has been reached and auto-submit active attempts.
        List<Examination> expiredOngoing = examinationRepository.findOngoingPastDeadline(now);
        for (Examination exam : expiredOngoing) {
            exam.setStatus(ExamStatus.COMPLETED);
            examinationRepository.save(exam);
            int submitted = examAttemptService.autoSubmitInProgressForExam(exam.getId(), "DEADLINE_REACHED");
            log.info("Exam {} ({}) automatically completed at deadline {}; auto-submitted {} attempt(s).",
                    exam.getId(), exam.getExamCode(), now, submitted);
        }

        // 3. Safety net: finalize any lingering IN_PROGRESS attempts whose exam is already COMPLETED/CLOSED/EXPIRED,
        //    and idempotently evaluate & publish eligible results once the deadline has passed.
        List<Examination> finishedExams = examinationRepository.findByStatusIn(
                List.of(ExamStatus.COMPLETED, ExamStatus.CLOSED, ExamStatus.EXPIRED)
        );
        for (Examination exam : finishedExams) {
            examAttemptService.autoSubmitInProgressForExam(exam.getId(), "DEADLINE_REACHED");
            try {
                resultService.autoEvaluateAndPublishAfterDeadline(exam.getId());
            } catch (Exception ex) {
                log.warn("Post-deadline automatic result publication skipped for exam {} ({}): {}",
                        exam.getId(), exam.getExamCode(), ex.getMessage());
            }
        }
    }
}
