package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PortalRefinementIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository examAttemptRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void activeEndTimeUpdatePasswordDeleteAllAndForgotPasswordWork() throws Exception {
        UserAccount officer = userAccountRepository.findByEmailIgnoreCase("tap@nitandhra.ac.in").orElseThrow();
        officer.setPasswordHash(passwordEncoder.encode("OfficerPass#123"));
        userAccountRepository.save(officer);

        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        Long q1Id = questionRepository.findAll().get(0).getId();

        // 1. Forgot-password OTP responds immediately and does not enumerate unknown emails
        long t0 = System.currentTimeMillis();
        mockMvc.perform(post("/api/auth/officer/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "unknown.user@university.edu"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        long elapsedMs = System.currentTimeMillis() - t0;
        assertThat(elapsedMs).isLessThan(3000L);

        // 2. Create and publish a SCHEDULED examination (window >= duration), then change its endTime
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime initialStart = now.minusSeconds(10).truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime initialEnd = now.plusMinutes(65).truncatedTo(ChronoUnit.SECONDS);

        MvcResult createRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "ENDTIME-01"),
                                Map.entry("title", "End Time Adjustment Exam"),
                                Map.entry("durationMinutes", 60),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", initialStart.toString()),
                                Map.entry("endTime", initialEnd.toString()),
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
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Student starts an active attempt (expiresAt capped at initialEnd)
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
        Long attemptId = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data").path("attemptId").asLong();

        // Extend active examination endTime -> must update Examination.endTime AND active ExamAttempt.expiresAt
        LocalDateTime extendedEnd = initialEnd.plusMinutes(20).truncatedTo(ChronoUnit.SECONDS);
        mockMvc.perform(put("/api/examinations/" + examId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "ENDTIME-01"),
                                Map.entry("title", "End Time Adjustment Exam"),
                                Map.entry("durationMinutes", 60),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", initialStart.toString()),
                                Map.entry("endTime", extendedEnd.toString()),
                                Map.entry("questionIds", List.of(q1Id)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.endTime").value(org.hamcrest.Matchers.startsWith(extendedEnd.truncatedTo(ChronoUnit.MINUTES).toString())));

        ExamAttempt afterExtend = examAttemptRepository.findById(attemptId).orElseThrow();
        LocalDateTime expectedCap = afterExtend.getStartedAt().plusMinutes(60);
        LocalDateTime expectedExpiry = extendedEnd.isAfter(expectedCap) ? expectedCap : extendedEnd;
        assertThat(afterExtend.getExpiresAt().truncatedTo(ChronoUnit.MINUTES))
                .isEqualTo(expectedExpiry.truncatedTo(ChronoUnit.MINUTES));

        // Shortening active examination endTime WITHOUT confirmation must be rejected
        LocalDateTime shortenedEnd = now.plusMinutes(10).truncatedTo(ChronoUnit.SECONDS);
        mockMvc.perform(put("/api/examinations/" + examId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "ENDTIME-01"),
                                Map.entry("title", "End Time Adjustment Exam"),
                                Map.entry("durationMinutes", 60),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", initialStart.toString()),
                                Map.entry("endTime", shortenedEnd.toString()),
                                Map.entry("confirmShortenEndTime", false),
                                Map.entry("questionIds", List.of(q1Id)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isBadRequest());

        // Shortening WITH confirmShortenEndTime=true succeeds and updates active attempt expiresAt
        mockMvc.perform(put("/api/examinations/" + examId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "ENDTIME-01"),
                                Map.entry("title", "End Time Adjustment Exam"),
                                Map.entry("durationMinutes", 60),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", initialStart.toString()),
                                Map.entry("endTime", shortenedEnd.toString()),
                                Map.entry("confirmShortenEndTime", true),
                                Map.entry("questionIds", List.of(q1Id)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isOk());

        ExamAttempt afterShorten = examAttemptRepository.findById(attemptId).orElseThrow();
        assertThat(afterShorten.getExpiresAt().truncatedTo(ChronoUnit.MINUTES))
                .isEqualTo(shortenedEnd.truncatedTo(ChronoUnit.MINUTES));

        // 3. Password-verified Delete All Examinations
        // Create a disposable DRAFT exam to verify deletion
        mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "DEL-DRAFT-01"),
                                Map.entry("title", "Disposable Draft"),
                                Map.entry("durationMinutes", 20),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.plusHours(2).toString()),
                                Map.entry("endTime", now.plusHours(3).toString()),
                                Map.entry("status", "DRAFT")
                        ))))
                .andExpect(status().isCreated());

        long countBefore = examinationRepository.count();
        long studentsBefore = studentRepository.count();
        long usersBefore = userAccountRepository.count();

        // Legacy query-param delete without password MUST fail
        mockMvc.perform(delete("/api/examinations").param("confirm", "DELETE_ALL").header("Authorization", officerToken))
                .andExpect(status().isBadRequest());

        // Incorrect password MUST fail and delete NOTHING
        mockMvc.perform(post("/api/examinations/delete-all")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("password", "WrongPassword!"))))
                .andExpect(status().isForbidden());
        assertThat(examinationRepository.count()).isEqualTo(countBefore);

        // Correct password deletes eligible non-active exams, skips active exam, preserves students & accounts
        MvcResult delRes = mockMvc.perform(post("/api/examinations/delete-all")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("password", "OfficerPass#123"))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode delData = objectMapper.readTree(delRes.getResponse().getContentAsString()).path("data");
        assertThat(delData.path("deletedCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(delData.path("skippedActiveCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(examinationRepository.findById(examId)).isPresent();
        assertThat(studentRepository.count()).isEqualTo(studentsBefore);
        assertThat(userAccountRepository.count()).isEqualTo(usersBefore);
    }
}
