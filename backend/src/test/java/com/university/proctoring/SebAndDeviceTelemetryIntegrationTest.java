package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SebAndDeviceTelemetryIntegrationTest {

    private static final String VALID_SEB_HASH = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository attemptRepository;

    private String bearerFor(UserAccount ua) {
        return "Bearer " + jwtService.generateAccessToken(ua.getId(), ua.getEmail(), ua.getRole());
    }

    @Test
    void verifiesSebModeConfigPingBatteryAndNetworkTelemetryEndToEnd() throws Exception {
        UserAccount officer = userAccountRepository.findByEmailIgnoreCase("tap@nitandhra.ac.in").orElseThrow();
        UserAccount student = userAccountRepository.findAll().stream()
                .filter(u -> u.getStudentId() != null && Boolean.TRUE.equals(u.getActive()))
                .findFirst().orElseThrow();
        String officerAuth = bearerFor(officer);
        String studentAuth = bearerFor(student);

        // 1. Lightweight authenticated ping endpoint works without DB/AI overhead
        mockMvc.perform(get("/api/health/ping").header("Authorization", studentAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ok").value(true))
                .andExpect(jsonPath("$.data.serverNow").isNotEmpty());

        // 2. Create an approved question and a SEB-protected active examination
        MvcResult qRes = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subject", "Computer Science",
                                "topic", "Security",
                                "difficulty", "EASY",
                                "questionType", "MCQ",
                                "sourceType", "MANUAL",
                                "approvalStatus", "APPROVED",
                                "questionText", "Which header verifies Safe Exam Browser config integrity?",
                                "marks", 4,
                                "options", List.of(
                                        Map.of("optionLabel", "A", "optionText", "X-SafeExamBrowser-ConfigKeyHash", "isCorrect", true, "sortOrder", 0),
                                        Map.of("optionLabel", "B", "optionText", "Accept-Language", "isCorrect", false, "sortOrder", 1)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long qId = objectMapper.readTree(qRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> examReq = new LinkedHashMap<>();
        examReq.put("examCode", "SEB-LOCK-1");
        examReq.put("title", "SEB Protected Exam");
        examReq.put("description", "Requires Safe Exam Browser");
        examReq.put("instructions", "Do not leave exam");
        examReq.put("departmentScope", "ALL");
        examReq.put("subject", "Computer Science");
        examReq.put("durationMinutes", 30);
        examReq.put("totalMarks", 4);
        examReq.put("passingMarks", 2);
        examReq.put("startTime", now.minusMinutes(1).toString());
        examReq.put("endTime", now.plusMinutes(45).toString());
        examReq.put("status", "DRAFT");
        examReq.put("requireIdVerification", false);
        examReq.put("requireCamera", false);
        examReq.put("requireMicrophone", false);
        examReq.put("requireScreenShare", false);
        examReq.put("requireSafeExamBrowser", true);
        examReq.put("releaseResultsAutomatically", true);
        examReq.put("eligibilityFilterJson", "{}");
        examReq.put("questionIds", List.of(qId));

        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(examReq)))
                .andExpect(status().isCreated())
                .andReturn();
        long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + examId + "/publish").header("Authorization", officerAuth))
                .andExpect(status().isOk());
        assertEquals(ExamStatus.ACTIVE, examinationRepository.findById(examId).orElseThrow().getStatus());

        // 3. Download .seb config (authenticated) and verify critical lockdown flags + correct readiness route
        MvcResult cfgRes = mockMvc.perform(get("/api/seb/config/" + examId)
                        .header("Authorization", studentAuth))
                .andExpect(status().isOk())
                .andReturn();
        String xml = cfgRes.getResponse().getContentAsString();
        assertTrue(xml.contains("/student/readiness/" + examId));
        assertTrue(xml.contains("<key>allowScreenSharing</key>"));
        assertTrue(xml.contains("<key>enableAltTab</key>"));
        assertTrue(xml.contains("<key>enableRightMouse</key>"));
        assertTrue(xml.contains("<key>browserWindowAllowReload</key>"));

        // 4. SEB status honestly reports BROWSER_MONITORED without official SEB header
        mockMvc.perform(get("/api/seb/status/" + examId).header("Authorization", studentAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sebVerified").value(false))
                .andExpect(jsonPath("$.data.launchMode").value("BROWSER_MONITORED"))
                .andExpect(jsonPath("$.data.browserOnlyLimitations", not(empty())));

        // 5. Starting a SEB-required exam without header is rejected server-side (403)
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", student.getStudentId()
                        ))))
                .andExpect(status().isForbidden());

        // 6. Starting with valid SEB header succeeds and stores start battery snapshot
        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentAuth)
                        .header("X-SafeExamBrowser-ConfigKeyHash", VALID_SEB_HASH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", student.getStudentId(),
                                "batteryPercent", 85,
                                "batteryCharging", true,
                                "batteryApiAvailable", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sebVerified").value(true))
                .andExpect(jsonPath("$.data.sebMode").value("SEB_VERIFIED"))
                .andExpect(jsonPath("$.data.batteryStartPercent").value(85))
                .andReturn();
        long attemptId = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data").path("attemptId").asLong();

        // 7. Send battery + connectivity interruption & reconnection telemetry
        mockMvc.perform(patch("/api/exam-attempts/" + attemptId + "/telemetry")
                        .header("Authorization", studentAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "batteryPercent", 18,
                                "batteryCharging", false,
                                "batteryApiAvailable", true,
                                "latencyMs", 1650,
                                "connectionType", "4g",
                                "networkEvent", "DISCONNECTED"
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/exam-attempts/" + attemptId + "/telemetry")
                        .header("Authorization", studentAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "batteryPercent", 16,
                                "batteryCharging", false,
                                "batteryApiAvailable", true,
                                "latencyMs", 42,
                                "connectionType", "4g",
                                "networkEvent", "RECONNECTED"
                        ))))
                .andExpect(status().isOk());

        // 8. Submit and confirm batteryEndPercent & interruption count persisted cleanly
        mockMvc.perform(post("/api/exam-attempts/" + attemptId + "/submit")
                        .header("Authorization", studentAuth))
                .andExpect(status().isOk());

        ExamAttempt saved = attemptRepository.findById(attemptId).orElseThrow();
        assertTrue(saved.getSebVerified());
        assertEquals("SEB_VERIFIED", saved.getSebMode());
        assertEquals(85, saved.getBatteryStartPercent());
        assertEquals(16, saved.getBatteryEndPercent());
        assertEquals(1, saved.getConnectionInterruptionsCount());
        assertEquals(42, saved.getLastLatencyMs());
        assertEquals("4g", saved.getLastConnectionType());
        assertNotNull(saved.getNetworkEventsJson());
        assertTrue(saved.getNetworkEventsJson().contains("DISCONNECTED"));
        assertTrue(saved.getNetworkEventsJson().contains("RECONNECTED"));
    }
}
