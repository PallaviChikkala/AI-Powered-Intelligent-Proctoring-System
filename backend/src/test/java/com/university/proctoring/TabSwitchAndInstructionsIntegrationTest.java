package com.university.proctoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.StudentRepository;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TabSwitchAndInstructionsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository attemptRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void instructionsAllowedBeforeReadinessAndThreeTabSwitchesAutoSubmitOnce() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        Long qId = questionRepository.findAll().get(0).getId();

        LocalDateTime now = LocalDateTime.now();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "TAB3-01"),
                                Map.entry("title", "Three Tab Switch Rule Exam"),
                                Map.entry("instructions", "Read instructions before readiness checks."),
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

        // Default policy MUST be AUTO_SUBMIT with maxTabSwitches = 3
        Examination exam = examinationRepository.findById(examId).orElseThrow();
        assertThat(exam.getMaxTabSwitches()).isEqualTo(3);

        mockMvc.perform(post("/api/examinations/" + examId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk());

        // 1. Agree to instructions BEFORE any readiness check (must return 200 and persist instructionsAgreed=true)
        mockMvc.perform(post("/api/proctoring/pre-exam/instructions/agree")
                        .header("Authorization", diyaToken)
                        .param("examinationId", String.valueOf(examId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.instructionsAgreed").value(true));

        // Start attempt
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

        String tabBody = objectMapper.writeValueAsString(Map.of(
                "attemptId", attemptId,
                "examinationId", examId,
                "durationSeconds", 3,
                "eventSource", "PAGE_VISIBILITY",
                "incompleteClose", false
        ));

        // Switch #1 -> warning 1/3, still IN_PROGRESS
        mockMvc.perform(post("/api/proctoring/tab-switches")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tabBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalTabSwitches").value(1))
                .andExpect(jsonPath("$.data.autoSubmitted").value(false));

        // Immediate duplicate burst event for switch #1 -> DUPLICATE_IGNORED, stays 1/3
        mockMvc.perform(post("/api/proctoring/tab-switches")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tabBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalTabSwitches").value(1))
                .andExpect(jsonPath("$.data.policyAction").value("DUPLICATE_IGNORED"));

        Thread.sleep(2100);

        // Switch #2 -> warning 2/3, still IN_PROGRESS
        mockMvc.perform(post("/api/proctoring/tab-switches")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tabBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalTabSwitches").value(2))
                .andExpect(jsonPath("$.data.autoSubmitted").value(false));

        Thread.sleep(2100);

        // Switch #3 -> AUTO_SUBMITTED immediately!
        mockMvc.perform(post("/api/proctoring/tab-switches")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tabBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalTabSwitches").value(3))
                .andExpect(jsonPath("$.data.autoSubmitted").value(true))
                .andExpect(jsonPath("$.data.policyAction").value("AUTO_SUBMITTED"));

        var finalized = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(finalized.getStatus()).isEqualTo(AttemptStatus.AUTO_SUBMITTED);
        assertThat(finalized.getSubmissionReason()).isEqualTo("TAB_SWITCH_LIMIT_EXCEEDED");

        // Reject further answers after auto-submit
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", qId,
                                "submittedTextAnswer", "Late answer after 3 tab switches"
                        ))))
                .andExpect(status().isConflict());
    }
}
