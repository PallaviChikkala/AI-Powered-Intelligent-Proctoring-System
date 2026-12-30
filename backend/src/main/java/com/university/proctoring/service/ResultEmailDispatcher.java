package com.university.proctoring.service;

import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.ResultEmailNotification;
import com.university.proctoring.repository.ResultEmailNotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class ResultEmailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(ResultEmailDispatcher.class);

    private final ResultEmailNotificationRepository notificationRepository;
    private final EmailService emailService;
    private final MasterSheetAuthorizationService masterSheetAuthorizationService;
    private final TransactionTemplate transactionTemplate;

    public ResultEmailDispatcher(
            ResultEmailNotificationRepository notificationRepository,
            EmailService emailService,
            MasterSheetAuthorizationService masterSheetAuthorizationService,
            TransactionTemplate transactionTemplate
    ) {
        this.notificationRepository = notificationRepository;
        this.emailService = emailService;
        this.masterSheetAuthorizationService = masterSheetAuthorizationService;
        this.transactionTemplate = transactionTemplate;
    }

    @Async("mailTaskExecutor")
    public void dispatchNotificationsAsync(Long examinationId, List<Long> notificationIds) {
        if (notificationIds == null || notificationIds.isEmpty()) return;
        log.info("Starting background result-release email dispatch for exam {} ({} notification(s))",
                examinationId, notificationIds.size());
        for (Long notificationId : notificationIds) {
            deliverSingle(notificationId);
        }
    }

    public void deliverSingle(Long notificationId) {
        record Payload(Long id, Long examId, String rollNumber, String email, String studentName, String examTitle, String skipReason) {}

        Payload payload = transactionTemplate.execute(status -> {
            // Atomically claim a PENDING row so concurrent workers never send duplicate emails
            int claimed = notificationRepository.claimPendingForDelivery(notificationId);
            if (claimed == 0) {
                return null;
            }
            ResultEmailNotification n = notificationRepository.findByIdWithDetails(notificationId).orElse(null);
            if (n == null) {
                return null;
            }
            Long examId = n.getExamination() != null ? n.getExamination().getId() : null;
            String rollNumber = n.getStudent() != null && n.getStudent().getStudentCode() != null
                    ? n.getStudent().getStudentCode().trim()
                    : "";
            String examTitle = n.getExamination() != null ? n.getExamination().getTitle() : "Examination";

            // Authoritative re-check strictly by roll number against the current ACTIVE Master Sheet
            // immediately prior to SMTP delivery so stale/unmatched records never receive emails.
            if (n.getStudent() == null || rollNumber.isEmpty()) {
                return new Payload(n.getId(), examId, rollNumber, null, null, examTitle,
                        "MISSING_ROLL_NUMBER: Student record has no roll number.");
            }
            Optional<MasterSheetRecord> masterRecOpt =
                    masterSheetAuthorizationService.findActiveMasterSheetRecordByRollNumber(n.getStudent());
            if (masterRecOpt.isEmpty()) {
                return new Payload(n.getId(), examId, rollNumber, null, null, examTitle,
                        "NOT_IN_ACTIVE_MASTER_SHEET: Roll number '" + rollNumber + "' is not present in the current active Master Sheet.");
            }
            MasterSheetRecord masterRec = masterRecOpt.get();
            String registeredEmail = MasterSheetAuthorizationService.resolveAuthoritativeCollegeEmail(masterRec);
            if (registeredEmail.isEmpty()) {
                return new Payload(n.getId(), examId, rollNumber, null, null, examTitle,
                        "MISSING_COLLEGE_EMAIL: Active Master Sheet record for '" + rollNumber + "' has no registered College Email (Personal Email cannot be substituted).");
            }
            String recipientName = masterRec.getFullName() != null && !masterRec.getFullName().isBlank()
                    ? masterRec.getFullName().trim()
                    : (n.getStudent().getFullName() != null ? n.getStudent().getFullName() : rollNumber);
            return new Payload(n.getId(), examId, rollNumber, registeredEmail, recipientName, examTitle, null);
        });
        if (payload == null) return;

        if (payload.skipReason() != null) {
            log.info("Skipping result-release email delivery for exam {} rollNumber={} notificationId={} reason={}",
                    payload.examId(), payload.rollNumber(), payload.id(), payload.skipReason());
            transactionTemplate.executeWithoutResult(status -> {
                ResultEmailNotification n = notificationRepository.findById(payload.id()).orElse(null);
                if (n == null || "SENT".equalsIgnoreCase(n.getStatus())) return;
                n.setStatus("SKIPPED");
                n.setLastError(payload.skipReason().length() > 950
                        ? payload.skipReason().substring(0, 950)
                        : payload.skipReason());
                n.setLastAttemptAt(LocalDateTime.now());
                notificationRepository.save(n);
            });
            return;
        }

        LocalDateTime attemptTime = LocalDateTime.now();
        String sendError = null;
        try {
            if (!emailService.isSmtpConfigured()) {
                throw new IllegalStateException("SMTP is not configured on this server. Configure SMTP_USERNAME and SMTP_PASSWORD.");
            }
            emailService.sendResultReleaseEmail(payload.email(), payload.studentName(), payload.examTitle());
        } catch (Exception ex) {
            String msg = ex.getMessage();
            sendError = (msg != null && !msg.isBlank()) ? msg : ex.getClass().getSimpleName();
            if (sendError.length() > 950) {
                sendError = sendError.substring(0, 950);
            }
            log.warn("Result-release email failed for exam {} rollNumber={} notification {} ({}): {}",
                    payload.examId(), payload.rollNumber(), payload.id(), payload.email(), sendError);
        }

        final String finalError = sendError;
        transactionTemplate.executeWithoutResult(status -> {
            ResultEmailNotification n = notificationRepository.findById(payload.id()).orElse(null);
            if (n == null || "SENT".equalsIgnoreCase(n.getStatus())) return;
            n.setRecipientEmail(payload.email());
            n.setAttempts((n.getAttempts() != null ? n.getAttempts() : 0) + 1);
            n.setLastAttemptAt(attemptTime);
            if (finalError == null) {
                n.setStatus("SENT");
                n.setSentAt(LocalDateTime.now());
                n.setLastError(null);
            } else {
                n.setStatus("FAILED");
                n.setLastError(finalError);
            }
            notificationRepository.save(n);
        });
    }
}
