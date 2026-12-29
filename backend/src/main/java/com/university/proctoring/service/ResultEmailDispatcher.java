package com.university.proctoring.service;

import com.university.proctoring.entity.ResultEmailNotification;
import com.university.proctoring.repository.ResultEmailNotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class ResultEmailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(ResultEmailDispatcher.class);

    private final ResultEmailNotificationRepository notificationRepository;
    private final EmailService emailService;
    private final TransactionTemplate transactionTemplate;

    public ResultEmailDispatcher(
            ResultEmailNotificationRepository notificationRepository,
            EmailService emailService,
            TransactionTemplate transactionTemplate
    ) {
        this.notificationRepository = notificationRepository;
        this.emailService = emailService;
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
        record Payload(Long id, String email, String studentName, String examTitle) {}

        Payload payload = transactionTemplate.execute(status -> {
            ResultEmailNotification n = notificationRepository.findByIdWithDetails(notificationId).orElse(null);
            if (n == null || "SENT".equalsIgnoreCase(n.getStatus())) {
                return null;
            }
            return new Payload(
                    n.getId(),
                    n.getRecipientEmail(),
                    n.getStudent().getFullName(),
                    n.getExamination().getTitle()
            );
        });
        if (payload == null) return;

        LocalDateTime attemptTime = LocalDateTime.now();
        String sendError = null;
        try {
            if (payload.email() == null || payload.email().isBlank()) {
                throw new IllegalStateException("Student record has no registered email address.");
            }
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
            log.warn("Result-release email failed for notification {} ({}): {}",
                    payload.id(), payload.email(), sendError);
        }

        final String finalError = sendError;
        transactionTemplate.executeWithoutResult(status -> {
            ResultEmailNotification n = notificationRepository.findById(payload.id()).orElse(null);
            if (n == null || "SENT".equalsIgnoreCase(n.getStatus())) return;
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
