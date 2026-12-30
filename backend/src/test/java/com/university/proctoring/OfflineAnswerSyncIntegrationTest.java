package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.QuestionOption;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.StudentAnswer;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.QuestionType;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.QuestionOptionRepository;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.StudentAnswerRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.repository.ViolationRepository;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OfflineAnswerSyncIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private QuestionOptionRepository questionOptionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository attemptRepository;
    @Autowired private StudentAnswerRepository studentAnswerRepository;
    @Autowired private ViolationRepository violationRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void disconnectNeverCreatesViolationAndStaleSyncNeverOverwritesNewerAnswer() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();

        List<QuestionOption> allOpts = questionOptionRepository.findAll();
        Question mcq = questionRepository.findAll().stream()
                .filter(q -> q.getQuestionType() == QuestionType.MCQ
                        && allOpts.stream().filter(o -> o.getQuestion().getId().equals(q.getId())).count() >= 2)
                .findFirst()
                .orElseThrow();
        List<QuestionOption> opts = allOpts.stream()
                .filter(o -> o.getQuestion().getId().equals(mcq.getId()))
                .toList();
        Long optOld = opts.get(0).getId();
        Long optNew = opts.get(1).getId();

        LocalDateTime now = LocalDateTime.now();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "OFF-SYNC-01"),
                                Map.entry("title", "Offline Sync Verification Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", mcq.getMarks()),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.minusMinutes(2).toString()),
                                Map.entry("endTime", now.plusMinutes(45).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(mcq.getId())),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + examId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk());
        Examination exam = examinationRepository.findById(examId).orElseThrow();
        assertThat(exam.getStatus()).isEqualTo(ExamStatus.ACTIVE);

        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId(),
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        Long attemptId = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data").path("attemptId").asLong();

        // 1. Internet disconnection & reconnection events MUST NEVER create violations or warnings
        mockMvc.perform(post("/api/violations")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "attemptId", attemptId,
                                "studentId", diya.getId(),
                                "examinationId", examId,
                                "violationType", "CONNECTION_INTERRUPTED",
                                "severity", "MEDIUM",
                                "source", "BROWSER_TELEMETRY",
                                "description", "Simulated Wi-Fi disconnect",
                                "eventId", "net-drop-1"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalWarningCount").value(0));

        assertThat(violationRepository.countByAttemptId(attemptId)).isZero();
        assertThat(attemptRepository.findById(attemptId).orElseThrow().getStatus()).isEqualTo(AttemptStatus.IN_PROGRESS);

        // 2. Save newer answer (optNew, ts=2000)
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", mcq.getId(),
                                "selectedOptionId", optNew,
                                "clientUpdatedAtMs", 2000L
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selectedOptionId").value(optNew))
                .andExpect(jsonPath("$.data.ignoredStale").value(false))
                .andExpect(jsonPath("$.data.duplicate").value(false));

        // 3. Replaying identical request (ts=2000) is idempotent
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", mcq.getId(),
                                "selectedOptionId", optNew,
                                "clientUpdatedAtMs", 2000L
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.selectedOptionId").value(optNew));

        // 4. Stale queued offline answer (optOld, ts=1500 < 2000) MUST NOT overwrite newer optNew
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", mcq.getId(),
                                "selectedOptionId", optOld,
                                "clientUpdatedAtMs", 1500L
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ignoredStale").value(true))
                .andExpect(jsonPath("$.data.selectedOptionId").value(optNew));

        // 5. Verify exactly 1 row persisted with optNew and clientUpdatedAtMs=2000
        List<StudentAnswer> rows = studentAnswerRepository.findByAttemptId(attemptId);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getSelectedOption().getId()).isEqualTo(optNew);
        assertThat(rows.get(0).getClientUpdatedAtMs()).isEqualTo(2000L);

        // 6. GET session returns clientUpdatedAtMs for safe client merge on refresh
        MvcResult getRes = mockMvc.perform(get("/api/exam-attempts/" + attemptId)
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = objectMapper.readTree(getRes.getResponse().getContentAsString());
        assertThat(root.path("data").path("questions").get(0).path("clientUpdatedAtMs").asLong()).isEqualTo(2000L);
    }
}
