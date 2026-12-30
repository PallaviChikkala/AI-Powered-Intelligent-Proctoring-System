package com.university.proctoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.QuestionRepository;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ViolationIdempotencyIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository attemptRepository;
    @Autowired private ViolationRepository violationRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void duplicateViolationEventIdsNeverDoubleCountWarnings() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        Long qId = questionRepository.findAll().get(0).getId();

        LocalDateTime now = LocalDateTime.now();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "IDEM-WARN-01"),
                                Map.entry("title", "Idempotent Warning Counter Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.minusMinutes(2).toString()),
                                Map.entry("endTime", now.plusMinutes(45).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(qId)),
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

        // 0/5 -> one confirmed phone incident (evt-1) => 1/5
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PHONE_DETECTED", "evt-phone-1", false, 1);
        // Same event received again => MUST remain 1/5
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PHONE_DETECTED", "evt-phone-1", true, 1);
        // New head-pose incident => 2/5
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PROLONGED_LOOKING_RIGHT", "evt-pose-1", false, 2);
        // New phone incident => 3/5
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PHONE_DETECTED", "evt-phone-2", false, 3);
        // Duplicate of second phone incident => MUST remain 3/5
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PHONE_DETECTED", "evt-phone-2", true, 3);
        // New eye-gaze incident => 4/5
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PROLONGED_LOOKING_AWAY", "evt-gaze-1", false, 4);

        ExamAttempt refreshed = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(refreshed.getViolationCount()).isEqualTo(4);
        assertThat(violationRepository.countByAttemptId(attemptId)).isEqualTo(4L);
    }

    @Test
    void autoSubmitsAtFiveWarningsWithExactPersistedBreakdownForStudentAndOfficer() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        Long qId = questionRepository.findAll().get(0).getId();

        LocalDateTime now = LocalDateTime.now();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "AUTO-BREAK-01"),
                                Map.entry("title", "Auto Submit Breakdown Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.minusMinutes(2).toString()),
                                Map.entry("endTime", now.plusMinutes(45).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(qId)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + examId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk());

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

        // 2 Phone detected (+ 1 duplicate ignored) + 2 Multiple faces detected + 1 Looking away = 5/5 AUTO_SUBMITTED
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PHONE_DETECTED", "ab-phone-1", false, 1);
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PHONE_DETECTED", "ab-phone-1", true, 1);
        postViolation(diyaToken, attemptId, examId, diya.getId(), "MULTIPLE_FACES_DETECTED", "ab-faces-1", false, 2);
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PROLONGED_LOOKING_AWAY", "ab-gaze-1", false, 3);
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PHONE_DETECTED", "ab-phone-2", false, 4);
        postViolation(diyaToken, attemptId, examId, diya.getId(), "MULTIPLE_FACES_DETECTED", "ab-faces-2", false, 5);

        ExamAttempt persisted = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(persisted.getStatus().name()).isEqualTo("AUTO_SUBMITTED");
        assertThat(persisted.getSubmissionReason()).isEqualTo("MAXIMUM_WARNINGS_REACHED");
        assertThat(persisted.getViolationCount()).isEqualTo(5);
        assertThat(persisted.getSubmissionSummaryJson()).isNotBlank();

        // Extra incoming AI event after 5/5 must NOT inflate the counter
        postViolation(diyaToken, attemptId, examId, diya.getId(), "PHONE_DETECTED", "ab-phone-3", true, 5);

        // Student refresh: GET /api/exam-attempts/{id}
        MvcResult sessionRes = mockMvc.perform(get("/api/exam-attempts/" + attemptId)
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AUTO_SUBMITTED"))
                .andExpect(jsonPath("$.data.submissionReason").value("MAXIMUM_WARNINGS_REACHED"))
                .andExpect(jsonPath("$.data.submissionSummaryMessage").value("Maximum warning limit reached (5/5)."))
                .andExpect(jsonPath("$.data.violationCount").value(5))
                .andExpect(jsonPath("$.data.maxWarnings").value(5))
                .andExpect(jsonPath("$.data.violationTimeline.length()").value(5))
                .andReturn();

        var sessionBreakdown = objectMapper.readTree(sessionRes.getResponse().getContentAsString())
                .path("data").path("violationBreakdown");
        assertThat(sessionBreakdown.size()).isEqualTo(3);
        Map<String, Integer> counts = new java.util.HashMap<>();
        sessionBreakdown.forEach(n -> counts.put(n.path("label").asText(), n.path("count").asInt()));
        assertThat(counts)
                .containsEntry("Phone detected", 2)
                .containsEntry("Multiple faces detected", 2)
                .containsEntry("Looking away", 1);

        // Officer report: GET /api/results/exam/{examId}/report
        MvcResult reportRes = mockMvc.perform(get("/api/results/exam/" + examId + "/report")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoSubmittedCount").value(1))
                .andReturn();
        var officerRows = objectMapper.readTree(reportRes.getResponse().getContentAsString()).path("data").path("rows");
        boolean foundDiya = false;
        for (var row : officerRows) {
            if (row.path("attemptId").asLong() == attemptId) {
                foundDiya = true;
                assertThat(row.path("attendanceStatus").asText()).isEqualTo("AUTO_SUBMITTED");
                assertThat(row.path("submissionReason").asText()).isEqualTo("MAXIMUM_WARNINGS_REACHED");
                assertThat(row.path("submissionSummaryMessage").asText()).isEqualTo("Maximum warning limit reached (5/5).");
                assertThat(row.path("totalViolations").asInt()).isEqualTo(5);
                Map<String, Integer> oCounts = new java.util.HashMap<>();
                row.path("violationBreakdown").forEach(n -> oCounts.put(n.path("label").asText(), n.path("count").asInt()));
                assertThat(oCounts)
                        .containsEntry("Phone detected", 2)
                        .containsEntry("Multiple faces detected", 2)
                        .containsEntry("Looking away", 1);
            }
        }
        assertThat(foundDiya).isTrue();
    }

    @Test
    void manualSubmitIsNeverLabelledAsWarningLimitAutoSubmission() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        Long qId = questionRepository.findAll().get(0).getId();

        LocalDateTime now = LocalDateTime.now();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "MANUAL-SUB-01"),
                                Map.entry("title", "Manual Submit Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.minusMinutes(2).toString()),
                                Map.entry("endTime", now.plusMinutes(45).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(qId)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + examId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk());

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

        mockMvc.perform(post("/api/exam-attempts/" + attemptId + "/submit?autoSubmit=false")
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptStatus").value("SUBMITTED"))
                .andExpect(jsonPath("$.data.submissionReason").value("MANUAL_SUBMIT"))
                .andExpect(jsonPath("$.data.submissionSummaryMessage").value("Submitted manually by the candidate."));

        mockMvc.perform(get("/api/exam-attempts/" + attemptId)
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.data.submissionReason").value("MANUAL_SUBMIT"))
                .andExpect(jsonPath("$.data.submissionSummaryMessage").value("Submitted manually by the candidate."));
    }

    private void postViolation(
            String token, Long attemptId, Long examId, Long studentId,
            String type, String eventId, boolean expectDuplicate, int expectTotal
    ) throws Exception {
        mockMvc.perform(post("/api/violations")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "attemptId", attemptId,
                                "examinationId", examId,
                                "studentId", studentId,
                                "violationType", type,
                                "severity", "HIGH",
                                "source", "AI_ENGINE",
                                "description", "Test " + eventId,
                                "eventId", eventId
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(expectDuplicate))
                .andExpect(jsonPath("$.data.totalWarningCount").value(expectTotal))
                .andExpect(jsonPath("$.data.eventId").value(eventId));
    }
}
