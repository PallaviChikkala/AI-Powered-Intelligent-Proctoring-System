package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.JwtService;
import com.university.proctoring.service.EmailService;
import com.university.proctoring.service.ExamAttemptService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ResultReleaseAndAnswerReviewIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExamQuestionRepository examQuestionRepository;
    @Autowired private ExamAttemptRepository examAttemptRepository;
    @Autowired private StudentAnswerRepository studentAnswerRepository;
    @Autowired private ExamResultRepository examResultRepository;
    @Autowired private ResultEmailNotificationRepository resultEmailNotificationRepository;
    @Autowired private ExamAttemptService examAttemptService;

    @MockitoBean private EmailService emailService;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private Question createMcq(String text, String explanation, int marks, String optAText, boolean aCorrect, String optBText, boolean bCorrect) {
        Question q = new Question();
        q.setSubject("CS");
        q.setTopic("Data Structures");
        q.setQuestionType(QuestionType.MCQ);
        q.setQuestionText(text);
        q.setExplanation(explanation);
        q.setMarks(marks);
        q.setApprovalStatus(ApprovalStatus.APPROVED);
        q.setSourceType(QuestionSourceType.MANUAL);

        QuestionOption a = new QuestionOption();
        a.setQuestion(q);
        a.setOptionLabel("A");
        a.setOptionText(optAText);
        a.setIsCorrect(aCorrect);
        a.setSortOrder(0);

        QuestionOption b = new QuestionOption();
        b.setQuestion(q);
        b.setOptionLabel("B");
        b.setOptionText(optBText);
        b.setIsCorrect(bCorrect);
        b.setSortOrder(1);

        q.setOptions(List.of(a, b));
        return questionRepository.save(q);
    }

    private void linkQuestion(Examination exam, Question q, int order) {
        ExamQuestion eq = new ExamQuestion();
        eq.setExamination(exam);
        eq.setQuestion(q);
        eq.setQuestionOrder(order);
        examQuestionRepository.save(eq);
    }

    private ExamAttempt startAttempt(Examination exam, Student student) {
        ExamAttempt att = new ExamAttempt();
        att.setExamination(exam);
        att.setStudent(student);
        att.setAttemptNumber(1);
        att.setStatus(AttemptStatus.IN_PROGRESS);
        att.setStartedAt(LocalDateTime.now().minusMinutes(10));
        att.setExpiresAt(LocalDateTime.now().plusMinutes(20));
        return examAttemptRepository.save(att);
    }

    private void saveOptionAnswer(ExamAttempt att, Question q, QuestionOption opt) {
        StudentAnswer sa = new StudentAnswer();
        sa.setAttempt(att);
        sa.setQuestion(q);
        sa.setSelectedOption(opt);
        studentAnswerRepository.save(sa);
    }

    private void waitUntilNoPending(Long examId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(8);
        while (System.currentTimeMillis() < deadline) {
            boolean anyPending = resultEmailNotificationRepository.findByExaminationIdWithDetails(examId).stream()
                    .anyMatch(n -> "PENDING".equalsIgnoreCase(n.getStatus()));
            if (!anyPending) return;
            Thread.sleep(100);
        }
    }

    @Test
    void releaseResultsSendsEmailsRetriesFailuresPreventsDuplicatesAndSecuresAnswerReview() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        Student s1 = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow();
        Student s2 = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        String s1Token = bearerFor(s1.getEmail());
        String s2Token = bearerFor(s2.getEmail());

        // Create exam with manual result release
        Examination exam = new Examination();
        exam.setExamCode("REV-TEST-101");
        exam.setTitle("Data Structures Review Test");
        exam.setDurationMinutes(30);
        exam.setTotalMarks(10);
        exam.setPassingMarks(4);
        exam.setStartTime(LocalDateTime.now().minusHours(1));
        exam.setEndTime(LocalDateTime.now().plusHours(1));
        exam.setStatus(ExamStatus.COMPLETED);
        exam.setReleaseResultsAutomatically(false);
        exam = examinationRepository.save(exam);

        // Q1: MCQ with explanation (correct = B: Queue)
        Question q1 = createMcq("Which data structure follows FIFO?", "Queues process elements in first-in, first-out order.", 2,
                "Stack", false, "Queue", true);
        // Q2: MCQ without explanation (correct = A: O(log n))
        Question q2 = createMcq("Binary search time complexity?", null, 2,
                "O(log n)", true, "O(n^2)", false);
        // Q3: MCQ with missing answer key (neither option marked correct)
        Question q3 = createMcq("Question missing key?", null, 2,
                "Option X", false, "Option Y", false);
        // Q4: Descriptive question (manually graded)
        Question q4 = new Question();
        q4.setSubject("CS");
        q4.setTopic("Trees");
        q4.setQuestionType(QuestionType.SHORT_ANSWER);
        q4.setQuestionText("Define a balanced BST.");
        q4.setMarks(4);
        q4.setApprovalStatus(ApprovalStatus.APPROVED);
        q4.setSourceType(QuestionSourceType.MANUAL);
        q4 = questionRepository.save(q4);

        linkQuestion(exam, q1, 1);
        linkQuestion(exam, q2, 2);
        linkQuestion(exam, q3, 3);
        linkQuestion(exam, q4, 4);

        // Student 1: Q1 correct (Queue), Q2 incorrect (O(n^2)), Q3 answered (missing key), Q4 answered
        ExamAttempt a1 = startAttempt(exam, s1);
        saveOptionAnswer(a1, q1, q1.getOptions().get(1)); // Queue (correct)
        saveOptionAnswer(a1, q2, q2.getOptions().get(1)); // O(n^2) (incorrect)
        saveOptionAnswer(a1, q3, q3.getOptions().get(0)); // missing key
        StudentAnswer s1Desc = new StudentAnswer();
        s1Desc.setAttempt(a1);
        s1Desc.setQuestion(q4);
        s1Desc.setSubmittedTextAnswer("Height difference between left and right subtrees is at most 1.");
        s1Desc = studentAnswerRepository.save(s1Desc);

        // Student 2: Q1 incorrect (Stack), Q2 unanswered, Q3 unanswered, Q4 unanswered
        ExamAttempt a2 = startAttempt(exam, s2);
        saveOptionAnswer(a2, q1, q1.getOptions().get(0)); // Stack (incorrect)

        // Submit both attempts through the real student submit endpoint
        mockMvc.perform(post("/api/exam-attempts/" + a1.getId() + "/submit")
                        .header("Authorization", s1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("studentId", s1.getId()))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/exam-attempts/" + a2.getId() + "/submit")
                        .header("Authorization", s2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("studentId", s2.getId()))))
                .andExpect(status().isOk());

        ExamResult r1 = examResultRepository.findByAttemptId(a1.getId()).orElseThrow();
        ExamResult r2 = examResultRepository.findByAttemptId(a2.getId()).orElseThrow();
        assertThat(r1.getPublicationStatus()).isEqualTo(PublicationStatus.PENDING);
        assertThat(r2.getPublicationStatus()).isEqualTo(PublicationStatus.PENDING);

        // Manually grade Student 1's descriptive answer
        mockMvc.perform(patch("/api/results/attempt/" + a1.getId() + "/answers/" + s1Desc.getId() + "/grade")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "marksAwarded", 3,
                                "evaluatorRemarks", "Clear definition; mention balance factor."
                        ))))
                .andExpect(status().isOk());

        // Security check 1: Before results release, student 1 CANNOT access answer review
        mockMvc.perform(get("/api/results/" + r1.getId() + "/review").header("Authorization", s1Token))
                .andExpect(status().isForbidden());

        // Configure EmailService mock: SMTP up, s1 succeeds, s2 throws failure
        when(emailService.isSmtpConfigured()).thenReturn(true);
        doNothing().when(emailService).sendResultReleaseEmail(eq(s1.getEmail()), eq(s1.getFullName()), eq(exam.getTitle()));
        doThrow(new IllegalStateException("SMTP timeout for recipient"))
                .when(emailService).sendResultReleaseEmail(eq(s2.getEmail()), eq(s2.getFullName()), eq(exam.getTitle()));

        // Officer releases results -> returns immediately, publishes results even though s2 email fails!
        mockMvc.perform(post("/api/results/exam/" + exam.getId() + "/publication")
                        .param("status", "PUBLISHED")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publishedCount").value(2))
                .andExpect(jsonPath("$.data.queuedEmailCount").value(2));

        waitUntilNoPending(exam.getId());

        // Both results remain PUBLISHED despite s2 email failure
        assertThat(examResultRepository.findById(r1.getId()).orElseThrow().getPublicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);
        assertThat(examResultRepository.findById(r2.getId()).orElseThrow().getPublicationStatus()).isEqualTo(PublicationStatus.PUBLISHED);

        // Notification tracking shows 1 SENT, 1 FAILED
        mockMvc.perform(get("/api/results/exam/" + exam.getId() + "/notifications").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.sent").value(1))
                .andExpect(jsonPath("$.data.failed").value(1));

        // Releasing again does NOT duplicate results or re-send to s1 (already SENT) or silently retry FAILED
        mockMvc.perform(post("/api/results/exam/" + exam.getId() + "/publication")
                        .param("status", "PUBLISHED")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publishedCount").value(0))
                .andExpect(jsonPath("$.data.alreadyPublishedCount").value(2))
                .andExpect(jsonPath("$.data.queuedEmailCount").value(0));

        verify(emailService, times(1)).sendResultReleaseEmail(eq(s1.getEmail()), anyString(), anyString());
        verify(emailService, times(1)).sendResultReleaseEmail(eq(s2.getEmail()), anyString(), anyString());

        // Retry failed emails -> fixes SMTP for s2, ONLY s2 is retried!
        doNothing().when(emailService).sendResultReleaseEmail(eq(s2.getEmail()), eq(s2.getFullName()), eq(exam.getTitle()));
        mockMvc.perform(post("/api/results/exam/" + exam.getId() + "/notifications/retry-failed")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.queuedNow").value(1));

        waitUntilNoPending(exam.getId());

        mockMvc.perform(get("/api/results/exam/" + exam.getId() + "/notifications").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sent").value(2))
                .andExpect(jsonPath("$.data.failed").value(0));

        verify(emailService, times(1)).sendResultReleaseEmail(eq(s1.getEmail()), anyString(), anyString());
        verify(emailService, times(2)).sendResultReleaseEmail(eq(s2.getEmail()), anyString(), anyString());

        // Security check 2: Student 2 CANNOT access Student 1's answer review
        mockMvc.perform(get("/api/results/" + r1.getId() + "/review").header("Authorization", s2Token))
                .andExpect(status().isForbidden());

        // Student 1 answer review contains accurate ordered details
        MvcResult rev1Res = mockMvc.perform(get("/api/results/" + r1.getId() + "/review").header("Authorization", s1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.obtainedMarks").value(5))
                .andExpect(jsonPath("$.data.totalMarks").value(10))
                .andExpect(jsonPath("$.data.correctCount").value(1))
                .andExpect(jsonPath("$.data.incorrectCount").value(1))
                .andExpect(jsonPath("$.data.unansweredCount").value(0))
                .andExpect(jsonPath("$.data.manualOrPendingCount").value(1))
                .andExpect(jsonPath("$.data.unavailableCount").value(1))
                .andReturn();
        JsonNode qs1 = objectMapper.readTree(rev1Res.getResponse().getContentAsString()).path("data").path("questions");
        assertThat(qs1.get(0).path("outcomeStatus").asText()).isEqualTo("CORRECT");
        assertThat(qs1.get(0).path("submittedAnswer").asText()).isEqualTo("B. Queue");
        assertThat(qs1.get(0).path("correctAnswer").asText()).isEqualTo("B. Queue");
        assertThat(qs1.get(0).path("marksAwarded").asInt()).isEqualTo(2);
        assertThat(qs1.get(0).path("explanation").asText()).contains("first-in, first-out");

        assertThat(qs1.get(1).path("outcomeStatus").asText()).isEqualTo("INCORRECT");
        assertThat(qs1.get(1).path("submittedAnswer").asText()).isEqualTo("B. O(n^2)");
        assertThat(qs1.get(1).path("correctAnswer").asText()).isEqualTo("A. O(log n)");
        assertThat(qs1.get(1).path("marksAwarded").asInt()).isEqualTo(0);

        // Missing answer key -> EVALUATION_UNAVAILABLE, no fabricated correct answer
        assertThat(qs1.get(2).path("outcomeStatus").asText()).isEqualTo("EVALUATION_UNAVAILABLE");
        assertThat(qs1.get(2).path("correctAnswer").isNull()).isTrue();

        // Descriptive question -> MANUAL_EVALUATED, no fabricated correct answer, shows marks & feedback
        assertThat(qs1.get(3).path("outcomeStatus").asText()).isEqualTo("MANUAL_EVALUATED");
        assertThat(qs1.get(3).path("correctAnswer").isNull()).isTrue();
        assertThat(qs1.get(3).path("marksAwarded").asInt()).isEqualTo(3);
        assertThat(qs1.get(3).path("evaluatorRemarks").asText()).isEqualTo("Clear definition; mention balance factor.");

        // Student 2 sees unanswered + incorrect accurately
        mockMvc.perform(get("/api/results/" + r2.getId() + "/review").header("Authorization", s2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.correctCount").value(0))
                .andExpect(jsonPath("$.data.incorrectCount").value(1))
                .andExpect(jsonPath("$.data.unansweredCount").value(2))
                .andExpect(jsonPath("$.data.unavailableCount").value(1))
                .andExpect(jsonPath("$.data.questions[0].submittedAnswer").value("A. Stack"))
                .andExpect(jsonPath("$.data.questions[0].correctAnswer").value("B. Queue"))
                .andExpect(jsonPath("$.data.questions[0].outcomeStatus").value("INCORRECT"))
                .andExpect(jsonPath("$.data.questions[1].outcomeStatus").value("UNANSWERED"));
    }
}
