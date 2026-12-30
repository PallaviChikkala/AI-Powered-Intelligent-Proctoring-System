package com.university.proctoring;

import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.ExamResult;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.ResultEmailNotification;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.MasterSheetValidationStatus;
import com.university.proctoring.entity.enums.PublicationStatus;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExamResultRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.MasterSheetBatchRepository;
import com.university.proctoring.repository.MasterSheetRecordRepository;
import com.university.proctoring.repository.ResultEmailNotificationRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.service.EmailService;
import com.university.proctoring.service.ResultEmailDispatcher;
import com.university.proctoring.service.ResultService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ResultEmailMasterSheetGatingTest {

    @MockitoBean private EmailService emailService;

    @Autowired private MasterSheetBatchRepository masterSheetBatchRepository;
    @Autowired private MasterSheetRecordRepository masterSheetRecordRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository examAttemptRepository;
    @Autowired private ExamResultRepository examResultRepository;
    @Autowired private ResultEmailNotificationRepository notificationRepository;
    @Autowired private ResultService resultService;
    @Autowired private ResultEmailDispatcher resultEmailDispatcher;

    private Student createStudent(String code, String name, String email) {
        Student s = new Student();
        s.setStudentCode(code);
        s.setFullName(name);
        s.setEmail(email);
        s.setDepartment("BTech");
        s.setBranch("CSE");
        s.setActive(true);
        return studentRepository.saveAndFlush(s);
    }

    private ExamResult createFinalizedResult(Examination exam, Student student, AttemptStatus status) {
        LocalDateTime now = LocalDateTime.now();
        ExamAttempt att = new ExamAttempt();
        att.setExamination(exam);
        att.setStudent(student);
        att.setAttemptNumber(1);
        att.setStatus(status);
        att.setStartedAt(now.minusMinutes(30));
        att.setExpiresAt(now.minusMinutes(5));
        att.setSubmittedAt(now.minusMinutes(10));
        att = examAttemptRepository.saveAndFlush(att);

        ExamResult res = new ExamResult();
        res.setAttempt(att);
        res.setExamination(exam);
        res.setStudent(student);
        res.setTotalQuestions(10);
        res.setAnsweredQuestions(10);
        res.setCorrectAnswers(8);
        res.setObtainedMarks(8);
        res.setTotalMarks(10);
        res.setPercentage(BigDecimal.valueOf(80.0));
        res.setPassed(true);
        res.setPublicationStatus(PublicationStatus.PENDING);
        res.setEvaluationStatus("EVALUATED");
        res.setEvaluatedAt(now);
        return examResultRepository.saveAndFlush(res);
    }

    @Test
    void resultReleaseEmailsOnlyGoToStudentsInCurrentActiveMasterSheetMatchedByRollNumber() {
        when(emailService.isSmtpConfigured()).thenReturn(true);

        // Ensure our test batch is the sole ACTIVE Master Sheet
        for (MasterSheetBatch existing : masterSheetBatchRepository.findByStatus(BatchStatus.ACTIVE)) {
            existing.setStatus(BatchStatus.ARCHIVED);
            masterSheetBatchRepository.saveAndFlush(existing);
        }

        MasterSheetBatch activeBatch = new MasterSheetBatch();
        activeBatch.setBatchName("Email Gating Active Sheet");
        activeBatch.setOriginalFilename("email_gating_master.xlsx");
        activeBatch.setStatus(BatchStatus.ACTIVE);
        activeBatch.setActivatedAt(LocalDateTime.now());
        activeBatch.setTotalRows(2);
        activeBatch.setValidRows(2);
        activeBatch.setSavedRows(2);
        activeBatch = masterSheetBatchRepository.saveAndFlush(activeBatch);

        // Valid student: stale email on Student row differs from authoritative Master Sheet email
        Student validStudent = createStudent("240099", "Valid Candidate", "stale.old@example.com");
        // Student absent by roll number (even though name/email resembles another record!)
        Student emailOnlyMismatch = createStudent("WRONG999", "Valid Candidate", "official.valid@nitandhra.ac.in");
        // Orphaned historical Diya Nair (seeded or created, NOT in current active Master Sheet)
        Student diya = studentRepository.findByStudentCode("UNI2026CS002")
                .orElseGet(() -> createStudent("UNI2026CS002", "Diya Nair", "diya.nair@student.university.edu"));

        MasterSheetRecord validRec = new MasterSheetRecord();
        validRec.setBatch(activeBatch);
        validRec.setRowNumber(1);
        validRec.setStudentCode(" 240099 ");
        validRec.setFullName("Valid Candidate Official");
        validRec.setEmail("official.valid@nitandhra.ac.in");
        validRec.setDepartment("BTech");
        validRec.setBranch("CSE");
        validRec.setValidationStatus(MasterSheetValidationStatus.VALID);
        masterSheetRecordRepository.saveAndFlush(validRec);

        MasterSheetRecord otherRec = new MasterSheetRecord();
        otherRec.setBatch(activeBatch);
        otherRec.setRowNumber(2);
        otherRec.setStudentCode("240100");
        otherRec.setFullName("Other Student");
        otherRec.setEmail("other.ms@nitandhra.ac.in");
        otherRec.setDepartment("BTech");
        otherRec.setBranch("EEE");
        otherRec.setValidationStatus(MasterSheetValidationStatus.VALID);
        masterSheetRecordRepository.saveAndFlush(otherRec);

        LocalDateTime now = LocalDateTime.now();
        Examination exam = new Examination();
        exam.setExamCode("EMAIL-GATE-01");
        exam.setTitle("Master Sheet Email Gating Exam");
        exam.setDurationMinutes(30);
        exam.setTotalMarks(10);
        exam.setPassingMarks(4);
        exam.setStartTime(now.minusHours(2));
        exam.setEndTime(now.minusHours(1));
        exam.setStatus(ExamStatus.COMPLETED);
        exam = examinationRepository.saveAndFlush(exam);

        ExamResult validRes = createFinalizedResult(exam, validStudent, AttemptStatus.SUBMITTED);
        ExamResult mismatchRes = createFinalizedResult(exam, emailOnlyMismatch, AttemptStatus.SUBMITTED);
        ExamResult diyaRes = createFinalizedResult(exam, diya, AttemptStatus.AUTO_SUBMITTED);

        // 1. Publish results -> only validStudent queued, using authoritative Master Sheet email
        Map<String, Object> pubSummary = resultService.setExamResultsPublication(exam.getId(), PublicationStatus.PUBLISHED);
        assertThat(pubSummary.get("publishedCount")).isEqualTo(3);
        assertThat(pubSummary.get("queuedEmailCount")).isEqualTo(1);
        assertThat(pubSummary.get("skippedUnmatchedMasterSheetCount")).isEqualTo(2);

        // Historical results MUST remain preserved (never deleted)
        assertThat(examResultRepository.findById(validRes.getId())).isPresent();
        assertThat(examResultRepository.findById(mismatchRes.getId())).isPresent();
        assertThat(examResultRepository.findById(diyaRes.getId())).isPresent();

        // Only validStudent has a queued notification, and its email comes strictly from the Master Sheet
        List<ResultEmailNotification> rows = notificationRepository.findByExaminationIdWithDetails(exam.getId());
        assertThat(rows).hasSize(1);
        ResultEmailNotification validNotif = rows.get(0);
        assertThat(validNotif.getStudent().getStudentCode()).isEqualTo("240099");
        assertThat(validNotif.getRecipientEmail()).isEqualTo("official.valid@nitandhra.ac.in");

        // Async mailTaskExecutor already dispatches validNotif; verify exactly ONE delivery
        // (and calling deliverSingle concurrently/again cannot double-send thanks to atomic claim)
        resultEmailDispatcher.deliverSingle(validNotif.getId());
        verify(emailService, timeout(5000).times(1)).sendResultReleaseEmail(
                eq("official.valid@nitandhra.ac.in"),
                eq("Valid Candidate Official"),
                eq("Master Sheet Email Gating Exam")
        );
        verify(emailService, never()).sendResultReleaseEmail(eq("stale.old@example.com"), anyString(), anyString());
        verify(emailService, never()).sendResultReleaseEmail(eq("diya.nair@student.university.edu"), anyString(), anyString());

        // 2. Re-publishing MUST NOT create duplicate notifications or re-send email
        clearInvocations(emailService);
        Map<String, Object> secondPub = resultService.setExamResultsPublication(exam.getId(), PublicationStatus.PUBLISHED);
        assertThat(secondPub.get("queuedEmailCount")).isEqualTo(0);
        assertThat(notificationRepository.findByExaminationIdWithDetails(exam.getId())).hasSize(1);
        verify(emailService, never()).sendResultReleaseEmail(anyString(), anyString(), anyString());

        // 3. Defense in depth: even if a PENDING notification row already exists for Diya Nair,
        //    ResultEmailDispatcher.deliverSingle MUST skip it without calling EmailService
        ResultEmailNotification staleDiyaNotif = new ResultEmailNotification();
        staleDiyaNotif.setExamination(exam);
        staleDiyaNotif.setStudent(diya);
        staleDiyaNotif.setResult(diyaRes);
        staleDiyaNotif.setRecipientEmail("diya.nair@student.university.edu");
        staleDiyaNotif.setStatus("PENDING");
        staleDiyaNotif.setAttempts(0);
        staleDiyaNotif = notificationRepository.saveAndFlush(staleDiyaNotif);

        resultEmailDispatcher.deliverSingle(staleDiyaNotif.getId());
        ResultEmailNotification afterDispatch = notificationRepository.findById(staleDiyaNotif.getId()).orElseThrow();
        assertThat(afterDispatch.getStatus()).isEqualTo("SKIPPED");
        assertThat(afterDispatch.getLastError()).contains("NOT_IN_ACTIVE_MASTER_SHEET");
        assertThat(afterDispatch.getLastError()).contains("UNI2026CS002");
        verify(emailService, never()).sendResultReleaseEmail(eq("diya.nair@student.university.edu"), anyString(), anyString());

        // 4. Retry FAILED emails: unmatched student gets SKIPPED, never re-queued
        staleDiyaNotif.setStatus("FAILED");
        notificationRepository.saveAndFlush(staleDiyaNotif);
        var retrySummary = resultService.retryFailedEmails(exam.getId());
        assertThat(retrySummary.queuedNow()).isEqualTo(0);
        assertThat(notificationRepository.findById(staleDiyaNotif.getId()).orElseThrow().getStatus()).isEqualTo("SKIPPED");
        assertThat(retrySummary.pending()).isEqualTo(0);
        assertThat(retrySummary.failed()).isEqualTo(0);
        assertThat(retrySummary.sent()).isEqualTo(1);
    }
}
