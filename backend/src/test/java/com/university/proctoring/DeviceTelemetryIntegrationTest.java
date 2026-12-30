package com.university.proctoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.ExamAttempt;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Verifies browser-independent exam entry, health ping, battery snapshots,
 * and network connectivity interruption/reconnection telemetry without any
 * external Safe Exam Browser software, headers, or configuration hashes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DeviceTelemetryIntegrationTest {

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
    void verifiesBrowserIndependentPingBatteryAndNetworkTelemetryEndToEnd() throws Exception {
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

        // 2. Create an approved question and an active standard browser examination
        MvcResult qRes = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subject", "Computer Science",
                                "topic", "Browser Monitoring",
                                "difficulty", "EASY",
                                "questionType", "MCQ",
                                "sourceType", "MANUAL",
                                "approvalStatus", "APPROVED",
                                "questionText", "Which browser event fires when a candidate switches tabs?",
                                "marks", 4,
                                "options", List.of(
                                        Map.of("optionLabel", "A", "optionText", "visibilitychange", "isCorrect", true, "sortOrder", 0),
                                        Map.of("optionLabel", "B", "optionText", "loadstart", "isCorrect", false, "sortOrder", 1)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long qId = objectMapper.readTree(qRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> examReq = new LinkedHashMap<>();
        examReq.put("examCode", "TELEM-BROWSER-1");
        examReq.put("title", "Browser Device Telemetry Exam");
        examReq.put("description", "Standard web browser examination with battery and network telemetry");
        examReq.put("instructions", "Remain in fullscreen mode throughout the examination.");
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

        // 3. Starting without instructions agreement must still be rejected (400)
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", student.getStudentId(),
                                "instructionsAgreed", false
                        ))))
                .andExpect(status().isBadRequest());

        // 4. Starting from a regular browser (NO SEB headers) after agreeing to instructions succeeds
        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", student.getStudentId(),
                                "instructionsAgreed", true,
                                "batteryPercent", 85,
                                "batteryCharging", true,
                                "batteryApiAvailable", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.batteryStartPercent").value(85))
                .andReturn();
        long attemptId = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data").path("attemptId").asLong();

        // 5. Send battery + connectivity interruption & reconnection telemetry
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

        // 6. Submit and confirm batteryEndPercent & interruption count persisted cleanly
        mockMvc.perform(post("/api/exam-attempts/" + attemptId + "/submit")
                        .header("Authorization", studentAuth))
                .andExpect(status().isOk());

        ExamAttempt saved = attemptRepository.findById(attemptId).orElseThrow();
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
