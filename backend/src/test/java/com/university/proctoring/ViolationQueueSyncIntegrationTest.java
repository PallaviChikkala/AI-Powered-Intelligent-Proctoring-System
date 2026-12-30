package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.Violation;
import com.university.proctoring.entity.enums.ReviewStatus;
import com.university.proctoring.entity.enums.ViolationSeverity;
import com.university.proctoring.entity.enums.ViolationSource;
import com.university.proctoring.entity.enums.ViolationType;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.repository.ViolationRepository;
import com.university.proctoring.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@TestPropertySource(properties = {
        "app.storage.local-dir=build/tmp/test-queue-uploads",
        "app.storage.scan-fallback-dirs=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ViolationQueueSyncIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ViolationRepository violationRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private Violation savePendingViolation(Examination exam, Student student, ViolationType type, String desc, String shotUrl) {
        Violation v = new Violation();
        v.setExamination(exam);
        v.setStudent(student);
        v.setViolationType(type);
        v.setSeverity(type == ViolationType.PHONE_DETECTED ? ViolationSeverity.HIGH : ViolationSeverity.MEDIUM);
        v.setSource(ViolationSource.AI_ENGINE);
        v.setDescription(desc);
        v.setScreenshotUrl(shotUrl);
        v.setReviewStatus(ReviewStatus.PENDING_REVIEW);
        v.setArchivedFromQueue(Boolean.FALSE);
        v.setOccurredAt(LocalDateTime.now());
        return violationRepository.save(v);
    }

    @Test
    void clearingEvidenceDoesNotArchiveIncidentsAndArchiveQueueSyncsOfficerDashboardPreservingAudit() throws Exception {
        // Isolate existing seeded violations so counts reflect our exact 4 test incidents
        for (Violation existing : violationRepository.findAll()) {
            existing.setArchivedFromQueue(Boolean.TRUE);
            existing.setArchivedAt(LocalDateTime.now());
            violationRepository.save(existing);
        }
        violationRepository.flush();

        String officerToken = bearerFor("tap@nitandhra.ac.in");
        Student student = studentRepository.findAll().get(0);
        Examination exam = examinationRepository.findAll().get(0);
        long totalBefore = violationRepository.count();

        List<Violation> four = new ArrayList<>();
        four.add(savePendingViolation(exam, student, ViolationType.PROLONGED_LOOKING_RIGHT, "Head turned RIGHT", "/uploads/evidence/qsync_1.jpg"));
        four.add(savePendingViolation(exam, student, ViolationType.PHONE_DETECTED, "Mobile phone detected #1", "/uploads/evidence/qsync_2.jpg"));
        four.add(savePendingViolation(exam, student, ViolationType.PHONE_DETECTED, "Mobile phone detected #2", "/uploads/evidence/qsync_3.jpg"));
        four.add(savePendingViolation(exam, student, ViolationType.PROLONGED_LOOKING_LEFT, "Head turned LEFT", "/uploads/evidence/qsync_4.jpg"));

        // Step 1: Before clearing anything -> Dashboard shows 4 pending and 4 recentIncidents
        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingViolationReviews").value(4))
                .andExpect(jsonPath("$.data.recentIncidents.length()").value(4))
                .andExpect(jsonPath("$.data.totalFlaggedIncidents").value(totalBefore + 4));

        // Step 2: Single Clear Evidence Images action removes images AND archives active queue rows
        // (preserving all historical audit rows with archived=true).
        mockMvc.perform(delete("/api/violations/evidence")
                        .param("confirm", "CLEAR_ALL")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/violations")
                        .param("hasEvidence", "true")
                        .param("archived", "false")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingViolationReviews").value(0))
                .andExpect(jsonPath("$.data.recentIncidents").isEmpty())
                .andExpect(jsonPath("$.data.totalFlaggedIncidents").value(totalBefore + 4));

        // Step 3: Archive queue without confirm token is rejected
        mockMvc.perform(post("/api/violations/archive-queue").header("Authorization", officerToken))
                .andExpect(status().isBadRequest());

        // Step 4: Verify cleared rows are preserved in archived audit history
        mockMvc.perform(get("/api/violations")
                        .param("archived", "true")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(4)));

        // Step 5: Archive queue is idempotent (0 remaining active rows)
        mockMvc.perform(post("/api/violations/archive-queue")
                        .param("confirm", "CLEAR_QUEUE")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.archivedCount").value(0))
                .andExpect(jsonPath("$.data.remainingActiveCount").value(0))
                .andExpect(jsonPath("$.data.remainingPendingCount").value(0))
                .andExpect(jsonPath("$.data.totalHistoricalCount").value(totalBefore + 4));

        // Step 6: Fresh officer JWT (simulating logout/login + refresh) sees 0 pending & empty recentIncidents, historical count intact
        String freshOfficerToken = bearerFor("tap@nitandhra.ac.in");
        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", freshOfficerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingViolationReviews").value(0))
                .andExpect(jsonPath("$.data.recentIncidents").isEmpty())
                .andExpect(jsonPath("$.data.totalFlaggedIncidents").value(totalBefore + 4));

        mockMvc.perform(get("/api/violations")
                        .param("archived", "false")
                        .header("Authorization", freshOfficerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());

        // Step 7: Verify all 4 audit records remain in DB with original PENDING_REVIEW status (not dismissed/confirmed)
        assertThat(violationRepository.count()).isEqualTo(totalBefore + 4);
        for (Violation orig : four) {
            Violation reloaded = violationRepository.findById(orig.getId()).orElseThrow();
            assertThat(reloaded.getArchivedFromQueue()).isTrue();
            assertThat(reloaded.getArchivedAt()).isNotNull();
            assertThat(reloaded.getReviewStatus()).isEqualTo(ReviewStatus.PENDING_REVIEW);
        }

        // Step 8: Historical audit API (no archived filter) still returns all preserved records
        MvcResult auditRes = mockMvc.perform(get("/api/violations").header("Authorization", freshOfficerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode auditData = objectMapper.readTree(auditRes.getResponse().getContentAsString()).path("data");
        assertThat(auditData.size()).isEqualTo((int) totalBefore + 4);

        // Step 9: A brand-new incident after archiving DOES appear in active queue & dashboard
        savePendingViolation(exam, student, ViolationType.PHONE_DETECTED, "Fresh post-clear incident", null);
        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", freshOfficerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingViolationReviews").value(1))
                .andExpect(jsonPath("$.data.recentIncidents.length()").value(1))
                .andExpect(jsonPath("$.data.recentIncidents[0].description").value("Fresh post-clear incident"));

        // Step 10: Reconciled active summary counts (totalAlertsCount == pending + confirmed + dismissed == activeQueueCount)
        mockMvc.perform(get("/api/violations/evidence/count").header("Authorization", freshOfficerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAlertsCount").value(1))
                .andExpect(jsonPath("$.data.pendingReviewCount").value(1))
                .andExpect(jsonPath("$.data.confirmedCount").value(0))
                .andExpect(jsonPath("$.data.dismissedCount").value(0))
                .andExpect(jsonPath("$.data.activeQueueCount").value(1))
                .andExpect(jsonPath("$.data.totalAvailableImages").value(0))
                .andExpect(jsonPath("$.data.clearableCount").value(1));

        // Step 11: Clear active alert that has NO image, verify all active counts drop to 0 while historical rows survive
        mockMvc.perform(delete("/api/violations/evidence")
                        .param("confirm", "CLEAR_ALL")
                        .header("Authorization", freshOfficerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.archivedRowsCount").value(1))
                .andExpect(jsonPath("$.data.deletedFilesCount").value(0))
                .andExpect(jsonPath("$.data.remainingActiveCount").value(0));

        mockMvc.perform(get("/api/violations/evidence/count").header("Authorization", freshOfficerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAlertsCount").value(0))
                .andExpect(jsonPath("$.data.pendingReviewCount").value(0))
                .andExpect(jsonPath("$.data.confirmedCount").value(0))
                .andExpect(jsonPath("$.data.dismissedCount").value(0))
                .andExpect(jsonPath("$.data.activeQueueCount").value(0))
                .andExpect(jsonPath("$.data.clearableCount").value(0));

        // Step 12: New PHONE_DETECTED alert via API is counted once; duplicate eventId is never double-counted
        String phonePayload = objectMapper.writeValueAsString(java.util.Map.of(
                "studentId", student.getId(),
                "examinationId", exam.getId(),
                "violationType", "PHONE_DETECTED",
                "severity", "HIGH",
                "source", "AI_ENGINE",
                "description", "Phone detected regression check",
                "eventId", "evt-phone-reconcile-001"
        ));
        mockMvc.perform(post("/api/violations")
                        .header("Authorization", freshOfficerToken)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(phonePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(false));

        mockMvc.perform(post("/api/violations")
                        .header("Authorization", freshOfficerToken)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(phonePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(true));

        mockMvc.perform(get("/api/violations/evidence/count").header("Authorization", freshOfficerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAlertsCount").value(1))
                .andExpect(jsonPath("$.data.pendingReviewCount").value(1))
                .andExpect(jsonPath("$.data.confirmedCount").value(0))
                .andExpect(jsonPath("$.data.dismissedCount").value(0))
                .andExpect(jsonPath("$.data.activeQueueCount").value(1));

        // Step 13: Re-check after confirming the new alert -> total stays 1, confirmed=1, pending=0
        Long newAlertId = objectMapper.readTree(
                        mockMvc.perform(get("/api/violations").param("archived", "false").header("Authorization", freshOfficerToken))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString())
                .path("data").get(0).path("id").asLong();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/violations/" + newAlertId + "/review")
                        .header("Authorization", freshOfficerToken)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of(
                                "reviewStatus", "REVIEWED_CONFIRMED",
                                "reviewerRemarks", "Verified phone alert"
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/violations/evidence/count").header("Authorization", freshOfficerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAlertsCount").value(1))
                .andExpect(jsonPath("$.data.pendingReviewCount").value(0))
                .andExpect(jsonPath("$.data.confirmedCount").value(1))
                .andExpect(jsonPath("$.data.dismissedCount").value(0));

        // Step 14: CSV and PDF export endpoints remain healthy
        mockMvc.perform(get("/api/results/export/csv").header("Authorization", freshOfficerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/results/export/pdf").header("Authorization", freshOfficerToken))
                .andExpect(status().isOk());
    }
}
