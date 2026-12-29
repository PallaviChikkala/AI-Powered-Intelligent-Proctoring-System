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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StudentDashboardCompletedExamTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository examAttemptRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private Examination createExam(String code, String title, ExamStatus status, LocalDateTime start, LocalDateTime end) {
        Examination e = new Examination();
        e.setExamCode(code);
        e.setTitle(title);
        e.setSubject("Testing");
        e.setDepartmentScope("ALL");
        e.setDurationMinutes(45);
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
    void finalizedAttemptsAreExcludedFromActiveAndUpcomingOnStudentDashboard() throws Exception {
        Student student = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow();
        String studentToken = bearerFor(student.getEmail());
        LocalDateTime now = LocalDateTime.now();

        Examination openActive = createExam("DASH-OPEN", "Open Active Exam", ExamStatus.ACTIVE, now.minusMinutes(10), now.plusHours(1));
        Examination submittedActive = createExam("DASH-SUB", "Submitted Active Exam", ExamStatus.ACTIVE, now.minusMinutes(10), now.plusHours(1));
        Examination autoSubActive = createExam("DASH-AUTO", "Auto-Submitted Active Exam", ExamStatus.ACTIVE, now.minusMinutes(10), now.plusHours(1));
        Examination upcoming = createExam("DASH-UP", "Upcoming Scheduled Exam", ExamStatus.SCHEDULED, now.plusDays(1), now.plusDays(1).plusHours(1));

        ExamAttempt a1 = new ExamAttempt();
        a1.setExamination(submittedActive);
        a1.setStudent(student);
        a1.setStatus(AttemptStatus.SUBMITTED);
        a1.setStartedAt(now.minusMinutes(9));
        a1.setSubmittedAt(now.minusMinutes(3));
        a1.setExpiresAt(now.plusMinutes(36));
        examAttemptRepository.save(a1);

        ExamAttempt a2 = new ExamAttempt();
        a2.setExamination(autoSubActive);
        a2.setStudent(student);
        a2.setStatus(AttemptStatus.AUTO_SUBMITTED);
        a2.setStartedAt(now.minusMinutes(8));
        a2.setSubmittedAt(now.minusMinutes(2));
        a2.setExpiresAt(now.plusMinutes(37));
        a2.setSubmissionReason("MAX_VIOLATIONS_EXCEEDED");
        examAttemptRepository.save(a2);

        MvcResult res = mockMvc.perform(get("/api/students/" + student.getId() + "/dashboard")
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
        List<Long> activeIds = data.path("activeExaminations").findValuesAsText("id").stream().map(Long::valueOf).toList();
        List<Long> upcomingIds = data.path("upcomingExaminations").findValuesAsText("id").stream().map(Long::valueOf).toList();
        List<Long> completedIds = data.path("completedExaminations").findValuesAsText("id").stream().map(Long::valueOf).toList();

        assertThat(activeIds).contains(openActive.getId());
        assertThat(activeIds).doesNotContain(submittedActive.getId(), autoSubActive.getId());
        assertThat(upcomingIds).contains(upcoming.getId());
        assertThat(upcomingIds).doesNotContain(submittedActive.getId(), autoSubActive.getId());
        assertThat(completedIds).contains(submittedActive.getId(), autoSubActive.getId());
    }
}
