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
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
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

        // Student cannot enter before scheduled startTime
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId()
                        ))))
                .andExpect(status().isBadRequest());

        // 2. Simulate start time arriving -> scheduler automatically transitions SCHEDULED -> ACTIVE (Ongoing)
        Examination exam = examinationRepository.findById(examId).orElseThrow();
        exam.setStartTime(LocalDateTime.now().minusSeconds(10));
        exam.setEndTime(LocalDateTime.now().plusMinutes(30));
        examinationRepository.save(exam);

        scheduler.reconcileAllScheduledExaminations();

        Examination started = examinationRepository.findById(examId).orElseThrow();
        assertThat(started.getStatus()).isEqualTo(ExamStatus.ACTIVE);

        // 3. Eligible student enters during the permitted window and saves an answer
        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId()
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

        // 5. Student cannot enter or submit after deadline
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId()
                        ))))
                .andExpect(status().isBadRequest());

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
