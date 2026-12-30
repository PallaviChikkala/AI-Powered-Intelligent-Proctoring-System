package com.university.proctoring.service;

import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;

    @Value("${app.mail.from-email:no-reply@uniproctor.edu}")
    private String fromEmail;

    @Value("${app.mail.from-name:NEXA}")
    private String fromName;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @Value("${spring.mail.password:}")
    private String mailPassword;

    @Value("${app.mail.require-smtp:true}")
    private boolean requireSmtp;

    public EmailService(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    public boolean isSmtpConfigured() {
        return mailUsername != null && !mailUsername.isBlank()
            && mailPassword != null && !mailPassword.isBlank()
            && fromEmail != null && !fromEmail.isBlank();
    }

    public void sendHtmlEmail(String to, String subject, String htmlBody) {
        if (!isSmtpConfigured()) {
            if (requireSmtp) {
                throw new IllegalStateException("SMTP is not configured on this server. Configure SMTP_USERNAME and SMTP_PASSWORD.");
            }
            log.warn("SMTP credentials are not configured; skipped sending '{}' to {}", subject, to);
            return;
        }
        long startMs = System.currentTimeMillis();
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromEmail, fromName);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(wrapBrandTemplate(subject, htmlBody), true);
            mailSender.send(message);
            log.info("SMTP email '{}' delivered to {} in {} ms", subject, to, System.currentTimeMillis() - startMs);
        } catch (Exception ex) {
            log.error("SMTP email delivery failed for {} after {} ms: {}", to, System.currentTimeMillis() - startMs, ex.getMessage());
            throw new IllegalStateException("Unable to send email via SMTP. Check SMTP configuration.");
        }
    }

    public boolean isSmtpRequired() {
        return requireSmtp;
    }

    @Async("mailTaskExecutor")
    public void sendOtpEmailAsync(String to, String recipientName, String otp, String purposeLabel) {
        try {
            sendOtpEmail(to, recipientName, otp, purposeLabel);
        } catch (Exception ex) {
            log.error("Async OTP email delivery failed for {} ({}): {}", to, purposeLabel, ex.getMessage());
        }
    }

    public void sendOtpEmail(String to, String recipientName, String otp, String purposeLabel) {
        String body = "<p>Dear " + escape(recipientName) + ",</p>"
            + "<p>Your one-time verification code for <strong>" + escape(purposeLabel) + "</strong> is:</p>"
            + "<div style='margin:20px 0;padding:16px;background:#f4f6fa;border-radius:10px;text-align:center;font-size:28px;font-weight:700;letter-spacing:6px;color:#3157A4;'>"
            + escape(otp) + "</div>"
            + "<p>This code is valid for <strong>5 minutes</strong>. Do not share this code with anyone.</p>";
        sendHtmlEmail(to, "NEXA — " + purposeLabel + " Verification Code", body);
    }

    public void sendExamOtpEmail(String to, String recipientName, String examTitle, String otp) {
        String body = "<p>Dear " + escape(recipientName) + ",</p>"
            + "<p>Your OTP for accessing the examination <strong>" + escape(examTitle) + "</strong> is:</p>"
            + "<div style='margin:20px 0;padding:16px;background:#f4f6fa;border-radius:10px;text-align:center;font-size:28px;font-weight:700;letter-spacing:6px;color:#3157A4;'>"
            + escape(otp) + "</div>"
            + "<p>This OTP expires in <strong>5 minutes</strong>. Do not share it with anyone.</p>";
        sendHtmlEmail(to, "Your Examination Verification OTP", body);
    }

    public void sendRegistrationConfirmation(String to, String name, String studentCode) {
        String body = "<p>Dear " + escape(name) + ",</p>"
            + "<p>Your NEXA Student Portal account (<strong>" + escape(studentCode) + "</strong>) has been verified and activated.</p>"
            + "<p>You can now sign in to view scheduled placement examinations and complete your readiness checks.</p>";
        sendHtmlEmail(to, "NEXA — Student Account Activated", body);
    }

    public void sendPasswordChangedEmail(String to, String name) {
        String body = "<p>Dear " + escape(name) + ",</p>"
            + "<p>Your NEXA account password was recently changed. If you did not perform this action, please contact NIT Andhra Pradesh Administration immediately.</p>";
        sendHtmlEmail(to, "NEXA — Password Changed Confirmation", body);
    }

    public void sendOfficerInvitation(String to, String name, String otp) {
        String body = "<p>Dear " + escape(name) + ",</p>"
            + "<p>You have been invited to the <strong>NEXA Officer Portal</strong> at NIT Andhra Pradesh.</p>"
            + "<p>Use the verification code below to verify your official email and set your password:</p>"
            + "<div style='margin:20px 0;padding:16px;background:#f4f6fa;border-radius:10px;text-align:center;font-size:28px;font-weight:700;letter-spacing:6px;color:#3157A4;'>"
            + escape(otp) + "</div>";
        sendHtmlEmail(to, "NEXA — Placement Officer Account Invitation", body);
    }

    public void sendExamScheduledEmail(String to, String name, String examTitle, String startTime) {
        String body = "<p>Dear " + escape(name) + ",</p>"
            + "<p>A new placement examination <strong>" + escape(examTitle) + "</strong> has been scheduled for your cohort.</p>"
            + "<p><strong>Start Time:</strong> " + escape(startTime) + "</p>"
            + "<p>Please complete your 5-step readiness check before entering the assessment.</p>";
        sendHtmlEmail(to, "NEXA — Examination Scheduled: " + examTitle, body);
    }

    public void sendExamReminderEmail(String to, String name, String examTitle, String startTime) {
        String body = "<p>Dear " + escape(name) + ",</p>"
            + "<p>Reminder: Your placement examination <strong>" + escape(examTitle) + "</strong> begins at <strong>" + escape(startTime) + "</strong>.</p>";
        sendHtmlEmail(to, "NEXA — Examination Reminder: " + examTitle, body);
    }

    public void sendExamSubmissionEmail(String to, String name, String examTitle, String submittedAt) {
        String body = "<p>Dear " + escape(name) + ",</p>"
            + "<p>Your submission for <strong>" + escape(examTitle) + "</strong> was recorded at <strong>" + escape(submittedAt) + "</strong>.</p>";
        sendHtmlEmail(to, "NEXA — Examination Submission Confirmed", body);
    }

    public void sendResultAnnouncementEmail(String to, String name, String examTitle) {
        sendResultReleaseEmail(to, name, examTitle);
    }

    public void sendResultReleaseEmail(String to, String name, String examTitle) {
        String safeExam = escape(examTitle);
        String body = "<p>Dear " + escape(name) + ",</p>"
            + "<p>The results for your examination <strong>" + safeExam + "</strong> have been officially released.</p>"
            + "<p>You can now sign in to the NEXA Student Portal to view:</p>"
            + "<ul style='margin:10px 0 16px 20px;padding:0;color:#1e293b;'>"
            + "<li>Your total marks and percentage.</li>"
            + "<li>Your examination result and status.</li>"
            + "<li>Your question-wise answers and evaluation.</li>"
            + "<li>Correct answers and explanations, where available.</li>"
            + "</ul>"
            + "<p>Please sign in to the NEXA Student Portal to review your performance.</p>"
            + "<p style='margin-top:20px;'>Regards,<br/><strong>NEXA</strong><br/>NIT Andhra Pradesh<br/>Examination and AI Monitoring Platform</p>";
        sendHtmlEmail(to, "Examination Results Released — " + (examTitle != null ? examTitle : "Examination"), body);
    }

    public void sendOfficerSubmissionAlert(String to, String officerName, String studentName, String examTitle) {
        String body = "<p>Dear " + escape(officerName) + ",</p>"
            + "<p>Candidate <strong>" + escape(studentName) + "</strong> has submitted <strong>" + escape(examTitle) + "</strong>.</p>";
        sendHtmlEmail(to, "NEXA — Candidate Submission Notification", body);
    }

    private String wrapBrandTemplate(String title, String content) {
        return "<div style='font-family:Inter,Arial,sans-serif;max-width:600px;margin:0 auto;border:1px solid #e2e8f0;border-radius:12px;overflow:hidden;'>"
            + "<div style='background:#3157A4;color:#ffffff;padding:18px 24px;'>"
            + "<h2 style='margin:0;font-size:18px;'>NEXA — NIT Andhra Pradesh</h2>"
            + "<p style='margin:2px 0 0;font-size:12px;opacity:0.9;'>Examination and AI Monitoring Platform</p>"
            + "<p style='margin:6px 0 0;font-size:11px;opacity:0.8;'>" + escape(title) + "</p>"
            + "</div>"
            + "<div style='padding:24px;color:#1e293b;font-size:14px;line-height:1.6;'>" + content + "</div>"
            + "<div style='background:#f8fafc;padding:14px 24px;font-size:11px;color:#64748b;border-top:1px solid #e2e8f0;'>"
            + "Official automated message from NEXA — NIT Andhra Pradesh (Examination and AI Monitoring Platform). Please do not reply."
            + "</div></div>";
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
