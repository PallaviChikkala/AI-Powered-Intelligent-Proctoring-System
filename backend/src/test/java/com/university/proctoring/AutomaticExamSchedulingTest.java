package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.ExamResult;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExamResultRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import com.university.proctoring.service.ExamLifecycleScheduler;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AutomaticExamSchedulingTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository attemptRepository;
    @Autowired private ExamResultRepository resultRepository;
    @Autowired private ExamLifecycleScheduler scheduler;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void automaticStartDeadlineAutoSubmitAndRestartRecoveryWork() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        Long qId = questionRepository.findAll().get(0).getId();

        LocalDateTime now = LocalDateTime.now();

        // 1. Create & publish a FUTURE exam -> must remain SCHEDULED
        MvcResult futureRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "AUTO-SCHED-01"),
                                Map.entry("title", "Scheduled Future Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.plusMinutes(30).toString()),
                                Map.entry("endTime", now.plusMinutes(90).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", true),
                                Map.entry("requireMicrophone", true),
                                Map.entry("requireScreenShare", true),
                                Map.entry("questionIds", List.of(qId)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long examId = objectMapper.readTree(futureRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + examId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SCHEDULED"));

        // Manual /activate endpoint must not exist
        mockMvc.perform(post("/api/examinations/" + examId + "/activate").header("Authorization", officerToken))
                .andExpect(status().is4xxClientError());

        // 1b. Early verification BEFORE scheduled start time must SUCCEED
        MvcResult preBeforeRes = mockMvc.perform(get("/api/proctoring/pre-exam/status")
                        .header("Authorization", diyaToken)
                        .param("examinationId", String.valueOf(examId))
                        .param("studentId", String.valueOf(diya.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.examStatus").value("SCHEDULED"))
                .andExpect(jsonPath("$.data.canEnterExam").value(false))
                .andExpect(jsonPath("$.data.cameraVerified").value(false))
                .andExpect(jsonPath("$.data.micVerified").value(false))
                .andExpect(jsonPath("$.data.screenShareVerified").value(false))
                .andReturn();
        JsonNode preBefore = objectMapper.readTree(preBeforeRes.getResponse().getContentAsString()).path("data");
        assertThat(preBefore.path("serverTime").asText()).isNotBlank();
        assertThat(preBefore.path("secondsUntilStart").asLong()).isGreaterThan(0L);

        mockMvc.perform(post("/api/proctoring/pre-exam/camera-check")
                        .header("Authorization", diyaToken)
                        .param("examinationId", String.valueOf(examId))
                        .param("passed", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cameraVerified").value(true));

        mockMvc.perform(post("/api/proctoring/pre-exam/mic-check")
                        .header("Authorization", diyaToken)
                        .param("examinationId", String.valueOf(examId))
                        .param("passed", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.micVerified").value(true));

        MvcResult ssStartRes = mockMvc.perform(post("/api/proctoring/screen-share/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "displaySurface", "monitor"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn();
        String ssToken = objectMapper.readTree(ssStartRes.getResponse().getContentAsString())
                .path("data").path("sessionToken").asText();
        assertThat(ssToken).isNotBlank();

        // Heartbeat while SCHEDULED must keep screen-share ACTIVE (not ENDED)
        mockMvc.perform(post("/api/proctoring/screen-share/" + ssToken + "/heartbeat")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "trackAlive", true,
                                "displaySurface", "monitor"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Simulated page refresh before start: persisted verification states must remain true, entry still blocked
        mockMvc.perform(get("/api/proctoring/pre-exam/status")
                        .header("Authorization", diyaToken)
                        .param("examinationId", String.valueOf(examId))
                        .param("studentId", String.valueOf(diya.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.examStatus").value("SCHEDULED"))
                .andExpect(jsonPath("$.data.canEnterExam").value(false))
                .andExpect(jsonPath("$.data.cameraVerified").value(true))
                .andExpect(jsonPath("$.data.micVerified").value(true))
                .andExpect(jsonPath("$.data.screenShareVerified").value(true));

        // Student cannot enter before scheduled startTime even after completing all verification checks
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId(),
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "screenShareSessionToken", ssToken,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isBadRequest());

        // Student cannot fetch questions directly before start time
        mockMvc.perform(get("/api/examinations/" + examId + "/questions")
                        .header("Authorization", diyaToken))
                .andExpect(status().isForbidden());

        // No active attempt must be created prematurely
        assertThat(attemptRepository.findByExaminationIdAndStudentIdAndStatus(examId, diya.getId(), AttemptStatus.IN_PROGRESS))
                .isEmpty();

        // 2. Simulate start time arriving -> scheduler automatically transitions SCHEDULED -> ACTIVE (Ongoing)
        Examination exam = examinationRepository.findById(examId).orElseThrow();
        exam.setStartTime(LocalDateTime.now().minusSeconds(10));
        exam.setEndTime(LocalDateTime.now().plusMinutes(30));
        examinationRepository.save(exam);

        scheduler.reconcileAllScheduledExaminations();

        Examination started = examinationRepository.findById(examId).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(ExamStatus.ACTIVE);

        // Pre-exam status now allows entry without repeating verification
        mockMvc.perform(get("/api/proctoring/pre-exam/status")
                        .header("Authorization", diyaToken)
                        .param("examinationId", String.valueOf(examId))
                        .param("studentId", String.valueOf(diya.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.examStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.canEnterExam").value(true))
                .andExpect(jsonPath("$.data.secondsUntilStart").value(0))
                .andExpect(jsonPath("$.data.cameraVerified").value(true))
                .andExpect(jsonPath("$.data.micVerified").value(true))
                .andExpect(jsonPath("$.data.screenShareVerified").value(true));

        // 3. Eligible student enters during the permitted window and saves an answer
        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId(),
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "screenShareSessionToken", ssToken,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data");
        Long attemptId = startData.path("attemptId").asLong();
        Long optId = startData.path("questions").get(0).path("options").get(1).path("id").asLong();

        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", qId,
                                "selectedOptionId", optId
                        ))))
                .andExpect(status().isOk());

        // 4. Simulate deadline arriving -> scheduler automatically transitions ACTIVE -> COMPLETED & auto-submits attempt
        Examination ongoing = examinationRepository.findById(examId).orElseThrow();
        ongoing.setEndTime(LocalDateTime.now().minusSeconds(5));
        examinationRepository.save(ongoing);

        scheduler.reconcileOnStartup(); // also verifies restart recovery path

        Examination completed = examinationRepository.findById(examId).orElseThrow();
        assertThat(completed.getStatus()).isEqualTo(ExamStatus.COMPLETED);

        ExamAttempt autoSubmitted = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(autoSubmitted.getStatus()).isEqualTo(AttemptStatus.AUTO_SUBMITTED);
        assertThat(autoSubmitted.getSubmissionReason()).isEqualTo("DEADLINE_REACHED");

        // Saved answer preserved and result generated
        ExamResult result = resultRepository.findByAttemptId(attemptId).orElseThrow();
        assertThat(result.getAnsweredQuestions()).isEqualTo(1);

        // 5. Student cannot re-enter an already AUTO_SUBMITTED exam after deadline (409 Conflict)
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId(),
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isConflict());

        // 6. Publishing an exam whose window already started (start < now < end) starts immediately as ACTIVE
        MvcResult livePubRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "AUTO-LIVE-02"),
                                Map.entry("title", "Already Started Window Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", LocalDateTime.now().minusMinutes(5).toString()),
                                Map.entry("endTime", LocalDateTime.now().plusMinutes(30).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("questionIds", List.of(qId)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long liveExamId = objectMapper.readTree(livePubRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + liveExamId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // 7. Publishing an exam whose deadline already passed is rejected
        MvcResult pastRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "AUTO-PAST-03"),
                                Map.entry("title", "Expired Window Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", LocalDateTime.now().minusMinutes(60).toString()),
                                Map.entry("endTime", LocalDateTime.now().minusMinutes(5).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("questionIds", List.of(qId)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long pastExamId = objectMapper.readTree(pastRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + pastExamId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isBadRequest());
    }
}
