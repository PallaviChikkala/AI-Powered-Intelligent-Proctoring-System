package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.StudentAnswerRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import com.university.proctoring.service.ExamLifecycleScheduler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ScheduledExamEditingAndMonitoringTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private StudentAnswerRepository studentAnswerRepository;
    @Autowired private ExamLifecycleScheduler scheduler;

    @MockitoBean private AiEngineClient aiEngineClient;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void scheduledExamEditingActiveLocksAndLiveMonitoringPipelineWork() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        List<Question> allQuestions = questionRepository.findAll();
        Long q1Id = allQuestions.get(0).getId();
        Long q2Id = allQuestions.size() > 1 ? allQuestions.get(1).getId() : q1Id;

        long initialExamCount = examinationRepository.count();
        LocalDateTime now = LocalDateTime.now();

        // 1. Create and publish a future SCHEDULED examination
        MvcResult createRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "EDIT-SCHED-01"),
                                Map.entry("title", "Original Scheduled Exam"),
                                Map.entry("subject", "Algorithms"),
                                Map.entry("description", "Initial description"),
                                Map.entry("instructions", "Initial instructions"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 5),
                                Map.entry("passingMarks", 2),
                                Map.entry("startTime", now.plusMinutes(45).toString()),
                                Map.entry("endTime", now.plusMinutes(105).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(q1Id)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long examId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + examId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SCHEDULED"));

        // 2. Edit the SCHEDULED exam in place (title, subject, description, instructions, window, marks, questions)
        LocalDateTime updatedStart = now.plusMinutes(60);
        LocalDateTime updatedEnd = now.plusMinutes(150);
        mockMvc.perform(put("/api/examinations/" + examId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "EDIT-SCHED-01"),
                                Map.entry("title", "Updated Scheduled Exam"),
                                Map.entry("subject", "Distributed Systems"),
                                Map.entry("description", "Updated description for students"),
                                Map.entry("instructions", "Updated instructions: read carefully."),
                                Map.entry("durationMinutes", 45),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 4),
                                Map.entry("startTime", updatedStart.toString()),
                                Map.entry("endTime", updatedEnd.toString()),
                                Map.entry("status", "DRAFT"), // Must NOT downgrade SCHEDULED back to DRAFT
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(q1Id, q2Id)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(examId))
                .andExpect(jsonPath("$.data.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.data.title").value("Updated Scheduled Exam"))
                .andExpect(jsonPath("$.data.subject").value("Distributed Systems"))
                .andExpect(jsonPath("$.data.description").value("Updated description for students"))
                .andExpect(jsonPath("$.data.instructions").value("Updated instructions: read carefully."))
                .andExpect(jsonPath("$.data.durationMinutes").value(45))
                .andExpect(jsonPath("$.data.totalMarks").value(10))
                .andExpect(jsonPath("$.data.assignedQuestionCount").value(q1Id.equals(q2Id) ? 1 : 2));

        // Verify NO duplicate exam row was created
        assertThat(examinationRepository.count()).isEqualTo(initialExamCount + 1);

        // Verify student upcoming-exams endpoint returns the updated fields
        mockMvc.perform(get("/api/examinations/student/" + diya.getId())
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id==" + examId + ")].title").value("Updated Scheduled Exam"))
                .andExpect(jsonPath("$.data[?(@.id==" + examId + ")].subject").value("Distributed Systems"))
                .andExpect(jsonPath("$.data[?(@.id==" + examId + ")].description").value("Updated description for students"));

        // 3. Move startTime to now-minus-5s via edit (window >= 45m duration) -> automatically starts via reconciliation
        LocalDateTime activeStart = LocalDateTime.now().minusSeconds(5);
        LocalDateTime activeEnd = LocalDateTime.now().plusMinutes(50);
        mockMvc.perform(put("/api/examinations/" + examId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "EDIT-SCHED-01"),
                                Map.entry("title", "Updated Scheduled Exam"),
                                Map.entry("subject", "Distributed Systems"),
                                Map.entry("description", "Updated description for students"),
                                Map.entry("instructions", "Updated instructions: read carefully."),
                                Map.entry("durationMinutes", 45),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 4),
                                Map.entry("startTime", activeStart.toString()),
                                Map.entry("endTime", activeEnd.toString()),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(q1Id, q2Id)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        scheduler.reconcileAllScheduledExaminations();
        Examination activeExam = examinationRepository.findById(examId).orElseThrow();
        assertThat(activeExam.getStatus()).isEqualTo(ExamStatus.ACTIVE);

        // 4. Student starts attempt & saves an answer
        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId(),
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data");
        Long attemptId = startData.path("attemptId").asLong();
        Long optId = startData.path("questions").get(0).path("options").get(0).path("id").asLong();
        Long answeredQId = startData.path("questions").get(0).path("questionId").asLong();

        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", answeredQId,
                                "selectedOptionId", optId
                        ))))
                .andExpect(status().isOk());

        // 5. While ACTIVE with an attempt, trying to alter duration or questions MUST be rejected
        mockMvc.perform(put("/api/examinations/" + examId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "EDIT-SCHED-01"),
                                Map.entry("title", "Should Fail"),
                                Map.entry("durationMinutes", 99),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 4),
                                Map.entry("startTime", activeStart.toString()),
                                Map.entry("endTime", activeEnd.toString()),
                                Map.entry("questionIds", List.of(q1Id)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isBadRequest());

        // Safe metadata edit on ACTIVE exam succeeds and preserves saved answers
        mockMvc.perform(put("/api/examinations/" + examId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "EDIT-SCHED-01"),
                                Map.entry("title", "Active Exam Clarified"),
                                Map.entry("subject", "Distributed Systems"),
                                Map.entry("description", "Clarification added safely"),
                                Map.entry("instructions", "Updated instructions: read carefully."),
                                Map.entry("durationMinutes", 45),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 4),
                                Map.entry("startTime", activeStart.toString()),
                                Map.entry("endTime", activeEnd.toString()),
                                Map.entry("questionIds", List.of(q1Id, q2Id)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Active Exam Clarified"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
        assertThat(studentAnswerRepository.findByAttemptId(attemptId)).hasSize(1);

        // 6. Live AI frame analysis through Spring Boot must NOT throw LazyInitializationException!
        MockMultipartFile frame = new MockMultipartFile("file", "frame.jpg", "image/jpeg", new byte[]{1, 2, 3, 4});

        Map<String, Object> singleFaceResp = new LinkedHashMap<>();
        singleFaceResp.put("ok", true);
        singleFaceResp.put("faceCount", 1);
        singleFaceResp.put("faceStatus", "SINGLE_FACE");
        singleFaceResp.put("detectionStatus", "NO_PHONE");
        singleFaceResp.put("phoneDetected", false);
        singleFaceResp.put("gazeDirection", "CENTER");
        singleFaceResp.put("headPoseDirection", "CENTER");
        singleFaceResp.put("headPose", Map.of("detectionStatus", "DETECTED", "yaw", 1.2, "pitch", 0.5, "roll", 0.1));
        singleFaceResp.put("events", List.of());
        when(aiEngineClient.analyzeMonitoringFrame(anyLong(), any(), any())).thenReturn(singleFaceResp);

        mockMvc.perform(multipart("/api/proctoring/ai/analyze-frame")
                        .file(frame)
                        .param("attemptId", String.valueOf(attemptId))
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ok").value(true))
                .andExpect(jsonPath("$.data.aiServiceStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.faceStatus").value("SINGLE_FACE"))
                .andExpect(jsonPath("$.data.faceCount").value(1));

        // Simulate genuine AI outage -> UNAVAILABLE (not NO_FACE)
        when(aiEngineClient.analyzeMonitoringFrame(anyLong(), any(), any())).thenReturn(null);
        mockMvc.perform(multipart("/api/proctoring/ai/analyze-frame")
                        .file(frame)
                        .param("attemptId", String.valueOf(attemptId))
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ok").value(false))
                .andExpect(jsonPath("$.data.aiServiceStatus").value("UNAVAILABLE"));

        // Simulate AI returning valid NO_FACE after recovery -> ACTIVE + NO_FACE (not UNAVAILABLE)
        Map<String, Object> noFaceResp = new LinkedHashMap<>();
        noFaceResp.put("ok", true);
        noFaceResp.put("faceCount", 0);
        noFaceResp.put("faceStatus", "NO_FACE");
        noFaceResp.put("detectionStatus", "NO_PHONE");
        noFaceResp.put("phoneDetected", false);
        noFaceResp.put("gazeDirection", "UNKNOWN");
        noFaceResp.put("headPoseDirection", "UNKNOWN");
        noFaceResp.put("events", List.of());
        when(aiEngineClient.analyzeMonitoringFrame(anyLong(), any(), any())).thenReturn(noFaceResp);

        mockMvc.perform(multipart("/api/proctoring/ai/analyze-frame")
                        .file(frame)
                        .param("attemptId", String.valueOf(attemptId))
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ok").value(true))
                .andExpect(jsonPath("$.data.aiServiceStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.faceStatus").value("NO_FACE"));
    }
}
