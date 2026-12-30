package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.ExamResult;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.QuestionOption;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.AnswerEvaluationStatus;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.PublicationStatus;
import com.university.proctoring.entity.enums.QuestionType;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExamResultRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.QuestionOptionRepository;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.ResultEmailNotificationRepository;
import com.university.proctoring.repository.StudentAnswerRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.repository.ViolationRepository;
import com.university.proctoring.security.JwtService;
import com.university.proctoring.service.ExamAttemptService;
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
class WarningAutoSubmitResultsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private QuestionOptionRepository questionOptionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository attemptRepository;
    @Autowired private ExamResultRepository examResultRepository;
    @Autowired private StudentAnswerRepository studentAnswerRepository;
    @Autowired private ViolationRepository violationRepository;
    @Autowired private ResultEmailNotificationRepository emailNotificationRepository;
    @Autowired private ExamAttemptService examAttemptService;
    @Autowired private ResultService resultService;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void warningAndTabSwitchAutoSubmissionsEvaluatePublishAndEmailNormally() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        List<Student> students = studentRepository.findAll().stream()
                .filter(s -> Boolean.TRUE.equals(s.getActive()))
                .limit(3)
                .toList();
        assertThat(students).hasSizeGreaterThanOrEqualTo(3);
        Student sManual = students.get(0);
        Student sFiveWarn = students.get(1);
        Student sThreeTab = students.get(2);

        String tManual = bearerFor(sManual.getEmail());
        String tFiveWarn = bearerFor(sFiveWarn.getEmail());
        String tThreeTab = bearerFor(sThreeTab.getEmail());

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
        Question subjective = questionRepository.findAll().stream()
                .filter(q -> q.getQuestionType() == QuestionType.SHORT_ANSWER || q.getQuestionType() == QuestionType.PARAGRAPH)
                .findFirst()
                .orElse(null);

        List<Long> qIds = subjective != null ? List.of(mcq.getId(), subjective.getId()) : List.of(mcq.getId());
        int totalMarks = mcq.getMarks() + (subjective != null ? subjective.getMarks() : 0);

        LocalDateTime now = LocalDateTime.now();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "WARN-RES-01"),
                                Map.entry("title", "Warning Auto-Submit Results Exam"),
                                Map.entry("durationMinutes", 45),
                                Map.entry("totalMarks", totalMarks),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.minusMinutes(10).toString()),
                                Map.entry("endTime", now.plusMinutes(40).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("tabSwitchPolicy", "AUTO_SUBMIT"),
                                Map.entry("maxTabSwitches", 3),
                                Map.entry("releaseResultsAutomatically", false),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", qIds),
                                Map.entry("eligibilityFilterJson", "{}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + examId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk());

        // Start attempts for all 3 students and save correct MCQ answers
        Long attManual = startAndSaveMcq(examId, sManual, tManual, mcq, correctOpt);
        Long attFiveWarn = startAndSaveMcq(examId, sFiveWarn, tFiveWarn, mcq, correctOpt);
        Long attThreeTab = startAndSaveMcq(examId, sThreeTab, tThreeTab, mcq, correctOpt);

        // Save subjective answer on the 3-tab-switch attempt to verify it stays PENDING while MCQ is graded
        if (subjective != null) {
            mockMvc.perform(put("/api/exam-attempts/" + attThreeTab + "/answer")
                            .header("Authorization", tThreeTab)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "questionId", subjective.getId(),
                                    "submittedTextAnswer", "Detailed student explanation saved before auto-submit."
                            ))))
                    .andExpect(status().isOk());
        }

        // 1. Manual submission
        mockMvc.perform(post("/api/exam-attempts/" + attManual + "/submit")
                        .header("Authorization", tManual)
                        .param("autoSubmit", "false"))
                .andExpect(status().isOk());

        // 2. Five confirmed warnings -> AUTO_SUBMITTED (MAXIMUM_WARNINGS_REACHED)
        for (int i = 1; i <= 5; i++) {
            mockMvc.perform(post("/api/violations")
                            .header("Authorization", tFiveWarn)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "attemptId", attFiveWarn,
                                    "examinationId", examId,
                                    "studentId", sFiveWarn.getId(),
                                    "violationType", "PROLONGED_LOOKING_LEFT",
                                    "severity", "MEDIUM",
                                    "source", "AI_ENGINE",
                                    "description", "Confirmed head turn #" + i,
                                    "eventId", "warn-res-5w-" + i
                            ))))
                    .andExpect(status().isOk());
        }

        // 3. Real 3 tab switches via POST /api/proctoring/tab-switches (with >2s spacing to clear burst dedupe) -> AUTO_SUBMITTED (TAB_SWITCH_LIMIT_EXCEEDED)
        for (int i = 1; i <= 3; i++) {
            if (i > 1) {
                Thread.sleep(2150);
            }
            mockMvc.perform(post("/api/proctoring/tab-switches")
                            .header("Authorization", tThreeTab)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "attemptId", attThreeTab,
                                    "examinationId", examId,
                                    "durationSeconds", 3
                            ))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.autoSubmitted").value(i == 3));
        }

        // Verify all 3 finalized cleanly with preserved answers, objective marks, and locked edits
        ExamAttempt aFive = attemptRepository.findById(attFiveWarn).orElseThrow();
        ExamAttempt aTab = attemptRepository.findById(attThreeTab).orElseThrow();
        assertThat(aFive.getStatus()).isEqualTo(AttemptStatus.AUTO_SUBMITTED);
        assertThat(aFive.getSubmissionReason()).isEqualTo("MAXIMUM_WARNINGS_REACHED");
        assertThat(violationRepository.countByAttemptId(attFiveWarn)).isEqualTo(5L);
        assertThat(aTab.getStatus()).isEqualTo(AttemptStatus.AUTO_SUBMITTED);
        assertThat(aTab.getSubmissionReason()).isEqualTo("TAB_SWITCH_LIMIT_EXCEEDED");

        // Further answer modification rejected after auto-submit
        mockMvc.perform(put("/api/exam-attempts/" + attFiveWarn + "/answer")
                        .header("Authorization", tFiveWarn)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", mcq.getId(),
                                "selectedOptionId", correctOpt.getId()
                        ))))
                .andExpect(status().isConflict());

        // Verify subjective answer stays PENDING while MCQ is AUTO_EVALUATED with full marks
        if (subjective != null) {
            var tabAnswers = studentAnswerRepository.findByAttemptId(attThreeTab);
            assertThat(tabAnswers).anyMatch(sa ->
                    sa.getQuestion().getId().equals(subjective.getId())
                            && sa.getEvaluationStatus() == AnswerEvaluationStatus.PENDING);
            assertThat(tabAnswers).anyMatch(sa ->
                    sa.getQuestion().getId().equals(mcq.getId())
                            && sa.getEvaluationStatus() == AnswerEvaluationStatus.AUTO_EVALUATED
                            && sa.getMarksAwarded().equals(mcq.getMarks()));
        }

        // Delete ExamResult for 5-warning attempt to prove backfill works (no NPE / no skipped student!)
        ExamResult fiveResOrig = examResultRepository.findByAttemptId(attFiveWarn).orElseThrow();
        examResultRepository.delete(fiveResOrig);
        examResultRepository.flush();
        assertThat(examResultRepository.findByAttemptId(attFiveWarn)).isEmpty();

        // Advance deadline to past -> post-deadline auto-publish must backfill missing result AND publish eligible students
        Examination exam = examinationRepository.findById(examId).orElseThrow();
        exam.setEndTime(LocalDateTime.now().minusMinutes(1));
        exam.setStatus(ExamStatus.COMPLETED);
        examinationRepository.save(exam);

        Map<String, Object> autoPub = resultService.autoEvaluateAndPublishAfterDeadline(examId);
        assertThat(autoPub.get("skipped")).isEqualTo(false);
        assertThat(autoPub.get("evaluatedCount")).isEqualTo(1); // backfilled the missing 5-warning result!

        // Both manual & 5-warning students are PUBLISHED with exact MCQ marks and queued emails
        ExamResult rManual = examResultRepository.findByAttemptId(attManual).orElseThrow();
        ExamResult rFive = examResultRepository.findByAttemptId(attFiveWarn).orElseThrow();
        ExamResult rTab = examResultRepository.findByAttemptId(attThreeTab).orElseThrow();
        assertThat(rManual.getPublicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
        assertThat(rFive.getPublicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
        assertThat(rFive.getObtainedMarks()).isEqualTo(mcq.getMarks());
        assertThat(rFive.getPassed()).isTrue();
        if (subjective != null) {
            // Subjective answer pending -> stays PENDING during automatic deadline publish
            assertThat(rTab.getPublicationStatus()).isEqualTo(PublicationStatus.PENDING);
        } else {
            assertThat(rTab.getPublicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
        }

        // Re-running auto-publish is idempotent (no duplicate results or email notifications)
        long emailsBeforeRerun = emailNotificationRepository.findByExaminationIdWithDetails(examId).size();
        resultService.autoEvaluateAndPublishAfterDeadline(examId);
        assertThat(emailNotificationRepository.findByExaminationIdWithDetails(examId)).hasSize((int) emailsBeforeRerun);

        // Officer-triggered Release Results publishes ALL results including 3-tab-switch attempt
        mockMvc.perform(post("/api/results/exam/" + examId + "/publication")
                        .header("Authorization", officerToken)
                        .param("status", "PUBLISHED"))
                .andExpect(status().isOk());

        assertThat(examResultRepository.findByAttemptId(attThreeTab).orElseThrow().getPublicationStatus())
                .isEqualTo(PublicationStatus.PUBLISHED);

        // All 3 students have exactly 1 email notification queued (no duplicates)
        assertThat(emailNotificationRepository.findByExaminationIdWithDetails(examId)).hasSize(3);

        // Student Results API returns exact marks & review access for 5-warning auto-submitted student
        MvcResult stuRes = mockMvc.perform(get("/api/results/student/" + sFiveWarn.getId())
                        .header("Authorization", tFiveWarn))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode arr = objectMapper.readTree(stuRes.getResponse().getContentAsString()).path("data");
        assertThat(arr.isArray()).isTrue();
        assertThat(arr).anyMatch(n -> n.path("attemptId").asLong() == attFiveWarn
                && "PUBLISHED".equals(n.path("publicationStatus").asText())
                && n.path("obtainedMarks").asInt() == mcq.getMarks()
                && n.path("totalMarks").asInt() == totalMarks
                && n.path("correctAnswers").asInt() == 1
                && n.path("incorrectAnswers").asInt() == 0
                && n.path("passed").asBoolean()
                && "MAXIMUM_WARNINGS_REACHED".equals(n.path("submissionReason").asText()));

        // Student Results API for 3-tab-switch attempt MUST also be visible after officer publishes,
        // preserving subjective pending status when subjective questions are present.
        MvcResult tabStuRes = mockMvc.perform(get("/api/results/student/" + sThreeTab.getId())
                        .header("Authorization", tThreeTab))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode tabArr = objectMapper.readTree(tabStuRes.getResponse().getContentAsString()).path("data");
        assertThat(tabArr).anyMatch(n -> n.path("attemptId").asLong() == attThreeTab
                && "PUBLISHED".equals(n.path("publicationStatus").asText())
                && n.path("obtainedMarks").asInt() == mcq.getMarks()
                && "TAB_SWITCH_LIMIT_EXCEEDED".equals(n.path("submissionReason").asText())
                && (subjective == null || (n.path("pendingSubjectiveCount").asInt() == 1
                    && "PENDING_EVALUATION".equals(n.path("evaluationStatus").asText()))));

        // Student Results API for normal manual submit student MUST also appear
        MvcResult manStuRes = mockMvc.perform(get("/api/results/student/" + sManual.getId())
                        .header("Authorization", tManual))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode manArr = objectMapper.readTree(manStuRes.getResponse().getContentAsString()).path("data");
        assertThat(manArr).anyMatch(n -> n.path("attemptId").asLong() == attManual
                && "PUBLISHED".equals(n.path("publicationStatus").asText())
                && n.path("obtainedMarks").asInt() == mcq.getMarks()
                && "MANUAL_SUBMIT".equals(n.path("submissionReason").asText()));

        // Officer Results report displays submission reasons and marks independently of violation count
        mockMvc.perform(get("/api/results/exam/" + examId + "/report")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoSubmittedCount").value(2))
                .andExpect(jsonPath("$.data.submittedCount").value(1));
    }

    private Long startAndSaveMcq(Long examId, Student s, String token, Question mcq, QuestionOption correctOpt) throws Exception {
        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", s.getId(),
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        Long attemptId = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data").path("attemptId").asLong();
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", mcq.getId(),
                                "selectedOptionId", correctOpt.getId()
                        ))))
                .andExpect(status().isOk());
        return attemptId;
    }
}
