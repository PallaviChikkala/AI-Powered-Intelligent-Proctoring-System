package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.ExamQuestion;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.QuestionOption;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.PublicationStatus;
import com.university.proctoring.entity.enums.QuestionType;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExamQuestionRepository;
import com.university.proctoring.repository.ExamResultRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.QuestionOptionRepository;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import com.university.proctoring.service.ResultService;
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
class AutoPublishAndAnalyticsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private QuestionOptionRepository questionOptionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamQuestionRepository examQuestionRepository;
    @Autowired private ExamAttemptRepository attemptRepository;
    @Autowired private ExamResultRepository examResultRepository;
    @Autowired private ResultService resultService;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void autoPublishesIdempotentlyAfterDeadlineAndServesFilteredAnalyticsAndExports() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();

        List<QuestionOption> allOpts = questionOptionRepository.findAll();
        Question mcq = questionRepository.findAll().stream()
                .filter(q -> q.getQuestionType() == QuestionType.MCQ
                        && allOpts.stream().anyMatch(o -> o.getQuestion().getId().equals(q.getId()) && Boolean.TRUE.equals(o.getIsCorrect())))
                .findFirst()
                .orElseThrow();
        QuestionOption correctOpt = allOpts.stream()
                .filter(o -> o.getQuestion().getId().equals(mcq.getId()) && Boolean.TRUE.equals(o.getIsCorrect()))
                .findFirst()
                .orElseThrow();

        LocalDateTime now = LocalDateTime.now();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "AUTO-PUB-01"),
                                Map.entry("title", "Auto Publication & Analytics Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", mcq.getMarks()),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.minusMinutes(10).toString()),
                                Map.entry("endTime", now.plusMinutes(20).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("releaseResultsAutomatically", false),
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

        // Start & submit attempt with the correct answer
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

        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", mcq.getId(),
                                "selectedOptionId", correctOpt.getId(),
                                "clientUpdatedAtMs", System.currentTimeMillis()
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/exam-attempts/" + attemptId + "/submit")
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk());

        // 1. Before deadline -> MUST NOT auto-publish
        Map<String, Object> beforeRes = resultService.autoEvaluateAndPublishAfterDeadline(examId);
        assertThat(beforeRes.get("skipped")).isEqualTo(true);
        assertThat(beforeRes.get("reason")).isEqualTo("DEADLINE_NOT_REACHED");
        assertThat(examResultRepository.findByAttemptId(attemptId).orElseThrow().getPublicationStatus())
                .isEqualTo(PublicationStatus.PENDING);

        // 2. Advance exam past deadline -> MUST auto-publish once and be idempotent on rerun
        Examination exam = examinationRepository.findById(examId).orElseThrow();
        exam.setEndTime(now.minusMinutes(1));
        exam.setStatus(ExamStatus.COMPLETED);
        examinationRepository.saveAndFlush(exam);

        Map<String, Object> firstRun = resultService.autoEvaluateAndPublishAfterDeadline(examId);
        assertThat(firstRun.get("skipped")).isEqualTo(false);
        assertThat(firstRun.get("publishedCount")).isEqualTo(1);
        assertThat(examResultRepository.findByAttemptId(attemptId).orElseThrow().getPublicationStatus())
                .isEqualTo(PublicationStatus.PUBLISHED);

        Map<String, Object> secondRun = resultService.autoEvaluateAndPublishAfterDeadline(examId);
        assertThat(secondRun.get("skipped")).isEqualTo(false);
        assertThat(secondRun.get("publishedCount")).isEqualTo(0);
        assertThat(secondRun.get("queuedEmailCount")).isEqualTo(0);

        // 3. Analytics endpoint returns exact persisted 90-100% bucket and department summary
        MvcResult analyticsRes = mockMvc.perform(get("/api/results/analytics")
                        .header("Authorization", officerToken)
                        .param("examinationId", String.valueOf(examId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalStudents").value(1))
                .andExpect(jsonPath("$.data.passedCount").value(1))
                .andExpect(jsonPath("$.data.overallBucket.range90To100").value(1))
                .andExpect(jsonPath("$.data.averagePercentage").value(100.0))
                .andReturn();
        JsonNode aRoot = objectMapper.readTree(analyticsRes.getResponse().getContentAsString());
        assertThat(aRoot.path("data").path("departmentBuckets")).hasSize(1);

        // Filtering to a non-matching score range yields 0 students
        mockMvc.perform(get("/api/results/analytics")
                        .header("Authorization", officerToken)
                        .param("examinationId", String.valueOf(examId))
                        .param("scoreRange", "BELOW_60"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalStudents").value(0));

        // 4. Excel (.xlsx) and PDF exports return valid non-empty binary payloads
        MvcResult xlsxRes = mockMvc.perform(get("/api/results/export/excel")
                        .header("Authorization", officerToken)
                        .param("examinationId", String.valueOf(examId)))
                .andExpect(status().isOk())
                .andReturn();
        byte[] xlsxBytes = xlsxRes.getResponse().getContentAsByteArray();
        assertThat(xlsxBytes.length).isGreaterThan(500);
        assertThat(xlsxBytes[0]).isEqualTo((byte) 'P');
        assertThat(xlsxBytes[1]).isEqualTo((byte) 'K'); // OOXML zip header

        MvcResult pdfRes = mockMvc.perform(get("/api/results/export/pdf")
                        .header("Authorization", officerToken)
                        .param("examinationId", String.valueOf(examId)))
                .andExpect(status().isOk())
                .andReturn();
        byte[] pdfBytes = pdfRes.getResponse().getContentAsByteArray();
        assertThat(pdfBytes.length).isGreaterThan(1000);
        assertThat(new String(pdfBytes, 0, 5)).isEqualTo("%PDF-");
    }
}
