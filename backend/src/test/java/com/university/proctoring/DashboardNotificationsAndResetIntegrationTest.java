package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Notification;
import com.university.proctoring.entity.OtpVerificationToken;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.Violation;
import com.university.proctoring.entity.enums.NotificationCategory;
import com.university.proctoring.entity.enums.RecipientType;
import com.university.proctoring.entity.enums.ReviewStatus;
import com.university.proctoring.entity.enums.ViolationSeverity;
import com.university.proctoring.entity.enums.ViolationSource;
import com.university.proctoring.entity.enums.ViolationType;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.NotificationRepository;
import com.university.proctoring.repository.OtpVerificationTokenRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.repository.ViolationRepository;
import com.university.proctoring.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DashboardNotificationsAndResetIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private ViolationRepository violationRepository;
    @Autowired private OtpVerificationTokenRepository otpRepo;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void clearNotificationsEvidenceSeparationThreeStepResetAndExportsWork() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        Student aarav = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow();
        String aaravToken = bearerFor(aarav.getEmail());
        Examination exam = examinationRepository.findAll().get(0);

        // 1. User-specific persistent Clear Notifications (does not delete shared rows or other users' inbox)
        Notification shared = new Notification();
        shared.setRecipientType(RecipientType.ALL);
        shared.setTitle("Shared Test Circular");
        shared.setMessage("Applies to all users");
        shared.setCategory(NotificationCategory.SYSTEM);
        notificationRepository.save(shared);

        long totalNotifsBefore = notificationRepository.count();

        mockMvc.perform(delete("/api/notifications/student/" + diya.getId()).header("Authorization", diyaToken))
                .andExpect(status().isOk());

        // Diya sees 0 notifications after clearing (persisted across reload)
        mockMvc.perform(get("/api/notifications/student/" + diya.getId()).header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        // Aarav still sees the shared notification AND shared row remains in DB
        assertThat(notificationRepository.count()).isEqualTo(totalNotifsBefore);
        MvcResult aaravNotifs = mockMvc.perform(get("/api/notifications/student/" + aarav.getId()).header("Authorization", aaravToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(aaravNotifs.getResponse().getContentAsString()).contains("Shared Test Circular");

        // Officer clears their own notifications independently
        mockMvc.perform(delete("/api/notifications/admin").header("Authorization", officerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/notifications/admin").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        // 2. Evidence Review vs Complete Incident History separation after Clear Evidence Images
        long violationsBefore = violationRepository.count();
        for (int i = 0; i < 4; i++) {
            Violation v = new Violation();
            v.setStudent(diya);
            v.setExamination(exam);
            v.setViolationType(ViolationType.PHONE_DETECTED);
            v.setSeverity(ViolationSeverity.HIGH);
            v.setSource(ViolationSource.AI_ENGINE);
            v.setDescription("Test phone evidence #" + (i + 1));
            v.setScreenshotUrl("/uploads/evidence/nonexistent_test_" + i + ".jpg");
            v.setReviewStatus(ReviewStatus.PENDING_REVIEW);
            v.setOccurredAt(LocalDateTime.now().minusMinutes(i));
            violationRepository.save(v);
        }

        // Before clearing: Evidence Review (hasEvidence=true) contains our 4 incidents
        MvcResult beforeClear = mockMvc.perform(get("/api/violations")
                        .param("hasEvidence", "true")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(beforeClear.getResponse().getContentAsString()).path("data").size())
                .isGreaterThanOrEqualTo(4);

        // Clear all evidence images
        mockMvc.perform(delete("/api/violations/evidence")
                        .param("confirm", "CLEAR_ALL")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clearedCount").value(org.hamcrest.Matchers.greaterThanOrEqualTo(4)));

        // After clearing: Evidence Review (hasEvidence=true) is EMPTY (stays empty on refresh)
        mockMvc.perform(get("/api/violations")
                        .param("hasEvidence", "true")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        // Complete Incident History still preserves ALL 4 original violation records (not deleted, not marked dismissed)
        MvcResult historyRes = mockMvc.perform(get("/api/violations")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode histData = objectMapper.readTree(historyRes.getResponse().getContentAsString()).path("data");
        assertThat(histData.size()).isEqualTo((int) violationsBefore + 4);
        assertThat(historyRes.getResponse().getContentAsString()).contains("Test phone evidence #1");
        assertThat(historyRes.getResponse().getContentAsString()).contains("Test phone evidence #4");

        // 3. 3-Step Forgot Password flow (backend OTP verify -> opaque resetToken -> password reset -> reuse rejected)
        OtpVerificationToken otpToken = new OtpVerificationToken();
        otpToken.setEmail("tap@nitandhra.ac.in");
        otpToken.setRole("OFFICER");
        otpToken.setPurpose("PASSWORD_RESET");
        otpToken.setOtpHash(passwordEncoder.encode("482913"));
        otpToken.setExpiresAt(LocalDateTime.now().plusMinutes(5));
        otpToken.setLastSentAt(LocalDateTime.now());
        otpToken.setAttempts(0);
        otpToken.setUsed(false);
        otpToken.setVerified(false);
        otpRepo.save(otpToken);

        // Wrong OTP rejected
        mockMvc.perform(post("/api/auth/officer/verify-reset-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "tap@nitandhra.ac.in", "otp", "000000"))))
                .andExpect(status().isBadRequest());

        // Valid OTP returns opaque resetToken
        MvcResult verifyRes = mockMvc.perform(post("/api/auth/officer/verify-reset-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "tap@nitandhra.ac.in", "otp", "482913"))))
                .andExpect(status().isOk())
                .andReturn();
        String resetToken = objectMapper.readTree(verifyRes.getResponse().getContentAsString()).path("data").path("resetToken").asText();
        assertThat(resetToken).isNotBlank();

        // Reset password using resetToken succeeds
        mockMvc.perform(post("/api/auth/officer/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "tap@nitandhra.ac.in",
                                "resetToken", resetToken,
                                "newPassword", "NewSecurePass#99"
                        ))))
                .andExpect(status().isOk());

        // Reusing resetToken MUST fail
        mockMvc.perform(post("/api/auth/officer/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "tap@nitandhra.ac.in",
                                "resetToken", resetToken,
                                "newPassword", "AnotherPass#11"
                        ))))
                .andExpect(status().isBadRequest());

        // Reusing OTP MUST fail
        mockMvc.perform(post("/api/auth/officer/verify-reset-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "tap@nitandhra.ac.in", "otp", "482913"))))
                .andExpect(status().isBadRequest());

        // Expired OTP MUST fail
        OtpVerificationToken expired = new OtpVerificationToken();
        expired.setEmail("tap@nitandhra.ac.in");
        expired.setRole("OFFICER");
        expired.setPurpose("PASSWORD_RESET");
        expired.setOtpHash(passwordEncoder.encode("654321"));
        expired.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        expired.setLastSentAt(LocalDateTime.now().minusMinutes(6));
        expired.setAttempts(0);
        expired.setUsed(false);
        expired.setVerified(false);
        otpRepo.save(expired);

        mockMvc.perform(post("/api/auth/officer/verify-reset-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "tap@nitandhra.ac.in", "otp", "654321"))))
                .andExpect(status().isBadRequest());

        // 4. Exam-specific CSV & PDF downloads
        MvcResult csvRes = mockMvc.perform(get("/api/results/export/csv")
                        .param("examinationId", String.valueOf(exam.getId()))
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(csvRes.getResponse().getHeader("Content-Disposition")).contains(exam.getExamCode()).contains("_Results.csv");
        String csvText = csvRes.getResponse().getContentAsString();
        assertThat(csvText).contains("S.No.,Student Name,Roll Number,Branch,Examination Name");

        MvcResult pdfRes = mockMvc.perform(get("/api/results/export/pdf")
                        .param("examinationId", String.valueOf(exam.getId()))
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(pdfRes.getResponse().getHeader("Content-Disposition")).contains(exam.getExamCode()).contains("_Results.pdf");
        assertThat(pdfRes.getResponse().getContentAsByteArray()).isNotEmpty();
    }
}
