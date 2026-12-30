package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.repository.*;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ExamEntryAndSubmissionStateIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private PreExamCheckStateRepository preExamCheckStateRepository;
    @Autowired private ExamAttemptRepository examAttemptRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private Examination createExam(String code, String title, ExamStatus status, LocalDateTime start, LocalDateTime end) {
        Examination e = new Examination();
        e.setExamCode(code);
        e.setTitle(title);
        e.setSubject("CS");
        e.setDepartmentScope("ALL");
        e.setDurationMinutes(30);
        e.setTotalMarks(10);
        e.setPassingMarks(5);
        e.setStartTime(start);
        e.setEndTime(end);
        e.setStatus(status);
        e.setRequireIdVerification(true);
        e.setRequireCamera(true);
        e.setRequireMicrophone(true);
        e.setRequireScreenShare(true);
        return examinationRepository.save(e);
    }

    @Test
    void enforcesInstructionsAgreementPreventsReopenAndExcludesFinalizedFromDashboard() throws Exception {
        Student student = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow();
        String studentToken = bearerFor(student.getEmail());
        LocalDateTime now = LocalDateTime.now();

        Examination activeExam = createExam("ENTRY-ACT-1", "Entry Flow Test", ExamStatus.ACTIVE, now.minusMinutes(5), now.plusHours(1));
        Examination autoExam = createExam("ENTRY-AUTO-1", "Auto Sub Test", ExamStatus.ACTIVE, now.minusMinutes(5), now.plusHours(1));
        Examination upcomingExam = createExam("ENTRY-UP-1", "Upcoming Test", ExamStatus.SCHEDULED, now.plusDays(1), now.plusDays(1).plusHours(1));

        // Seed all 4 passed pre-exam checks for activeExam
        PreExamCheckState pre = new PreExamCheckState();
        pre.setStudent(student);
        pre.setExamination(activeExam);
        pre.setIdVerified(true);
        pre.setOtpVerified(true);
        pre.setOtpVerifiedAt(now);
        pre.setCameraVerified(true);
        pre.setCameraVerifiedAt(now);
        pre.setMicVerified(true);
        pre.setMicVerifiedAt(now);
        pre.setScreenShareVerified(true);
        pre.setScreenShareVerifiedAt(now);
        pre.setFaceVerified(true);
        pre.setFaceVerifiedAt(now);
        pre.setFaceVerificationStatus("VERIFIED");
        preExamCheckStateRepository.save(pre);

        // 1. Attempting to start WITHOUT instructionsAgreed MUST be rejected (400)
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", activeExam.getId(),
                                "studentId", student.getId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", false
                        ))))
                .andExpect(status().isBadRequest());

        // 2. Starting WITH instructionsAgreed=true succeeds and persists agreement
        MvcResult started = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", activeExam.getId(),
                                "studentId", student.getId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        Long attemptId = objectMapper.readTree(started.getResponse().getContentAsString()).path("data").path("attemptId").asLong();
        ExamAttempt persisted = examAttemptRepository.findById(attemptId).orElseThrow();
        assertThat(persisted.getInstructionsAgreed()).isTrue();
        assertThat(persisted.getInstructionsAgreedAt()).isNotNull();

        // 3. Starting again while IN_PROGRESS returns the SAME attemptId (never duplicates)
        MvcResult resumed = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", activeExam.getId(),
                                "studentId", student.getId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        Long resumedId = objectMapper.readTree(resumed.getResponse().getContentAsString()).path("data").path("attemptId").asLong();
        assertThat(resumedId).isEqualTo(attemptId);

        // 4. Submit normally
        mockMvc.perform(post("/api/exam-attempts/" + attemptId + "/submit")
                        .header("Authorization", studentToken))
                .andExpect(status().isOk());

        // 5. Trying to start/reopen after submission MUST be rejected (409 Conflict)
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", activeExam.getId(),
                                "studentId", student.getId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isConflict());

        // 6. Seed an AUTO_SUBMITTED attempt on autoExam
        ExamAttempt autoAttempt = new ExamAttempt();
        autoAttempt.setExamination(autoExam);
        autoAttempt.setStudent(student);
        autoAttempt.setStatus(AttemptStatus.AUTO_SUBMITTED);
        autoAttempt.setStartedAt(now.minusMinutes(4));
        autoAttempt.setSubmittedAt(now.minusMinutes(1));
        autoAttempt.setExpiresAt(now.plusMinutes(26));
        autoAttempt.setSubmissionReason("MAXIMUM_WARNINGS_REACHED");
        examAttemptRepository.save(autoAttempt);

        // 7. Student dashboard MUST send Cache-Control: no-store and exclude BOTH finalized exams from active/upcoming
        MvcResult dashRes = mockMvc.perform(get("/api/students/" + student.getId() + "/dashboard")
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn();
        JsonNode data = objectMapper.readTree(dashRes.getResponse().getContentAsString()).path("data");
        List<Long> activeIds = data.path("activeExaminations").findValuesAsText("id").stream().map(Long::valueOf).toList();
        List<Long> upcomingIds = data.path("upcomingExaminations").findValuesAsText("id").stream().map(Long::valueOf).toList();
        List<Long> completedIds = data.path("completedExaminations").findValuesAsText("id").stream().map(Long::valueOf).toList();

        assertThat(activeIds).doesNotContain(activeExam.getId(), autoExam.getId());
        assertThat(upcomingIds).contains(upcomingExam.getId()).doesNotContain(activeExam.getId(), autoExam.getId());
        assertThat(completedIds).contains(activeExam.getId(), autoExam.getId());

        // 8. Student examinations list MUST send Cache-Control: no-store
        mockMvc.perform(get("/api/examinations/student/" + student.getId())
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }
}
