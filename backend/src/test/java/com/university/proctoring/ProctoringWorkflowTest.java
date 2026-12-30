package com.university.proctoring;

import com.university.proctoring.dto.AiIntegrationDto;
import com.university.proctoring.dto.ExamAttemptDto;
import com.university.proctoring.dto.QuestionDto;
import com.university.proctoring.dto.ResultDto;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.VerificationStatus;
import com.university.proctoring.entity.enums.ViolationSeverity;
import com.university.proctoring.entity.enums.ViolationType;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.PreExamCheckStateRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProctoringWorkflowTest {

    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private DashboardService dashboardService;
    @Autowired private ExamAttemptService examAttemptService;
    @Autowired private IdVerificationService idVerificationService;
    @Autowired private ViolationService violationService;
    @Autowired private ResultService resultService;
    @Autowired private PreExamCheckStateRepository preExamCheckStateRepository;

    @Test
    void endToEndAssessmentAndIntegrationFlowWorks() {
        assertThat(studentRepository.count()).isGreaterThanOrEqualTo(5);
        assertThat(examinationRepository.count()).isGreaterThanOrEqualTo(3);

        var adminSummary = dashboardService.getAdminSummary();
        assertThat(adminSummary.getTotalStudents()).isGreaterThanOrEqualTo(5);

        // Verified student Diya Nair (UNI2026CS002)
        var diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        var activeExam = examinationRepository.findByExamCode("PLC-2026-CS01").orElseThrow();

        var state = preExamCheckStateRepository.findByStudentIdAndExaminationId(diya.getId(), activeExam.getId())
                .orElseGet(() -> {
                    var s = new com.university.proctoring.entity.PreExamCheckState();
                    s.setStudent(diya);
                    s.setExamination(activeExam);
                    return s;
                });
        state.setOtpVerified(true);
        state.setOtpVerifiedAt(java.time.LocalDateTime.now());
        state.setIdVerified(true);
        preExamCheckStateRepository.save(state);

        ExamAttemptDto.StartRequest startReq = new ExamAttemptDto.StartRequest();
        startReq.setExaminationId(activeExam.getId());
        startReq.setStudentId(diya.getId());
        startReq.setIdVerified(true);
        startReq.setCameraActive(true);
        startReq.setMicrophoneActive(true);
        startReq.setScreenShareActive(true);
        startReq.setInstructionsAgreed(true);

        var session = examAttemptService.startOrResume(startReq);
        assertThat(session.getQuestions()).isNotEmpty();

        // Save first question answer
        var firstQ = session.getQuestions().get(0);
        ExamAttemptDto.SaveAnswerRequest ansReq = new ExamAttemptDto.SaveAnswerRequest();
        ansReq.setQuestionId(firstQ.getQuestionId());
        ansReq.setSelectedOptionId(firstQ.getOptions().get(1).getId());
        ansReq.setMarkedForReview(false);
        examAttemptService.saveAnswer(session.getAttemptId(), ansReq);

        // Submit & grade
        ResultDto.Response result = examAttemptService.submit(session.getAttemptId(), false);
        assertThat(result.getAttemptId()).isEqualTo(session.getAttemptId());
        assertThat(result.getTotalQuestions()).isEqualTo(session.getQuestions().size());

        // Export CSV & PDF
        byte[] csv = resultService.exportCsv(activeExam.getId());
        byte[] pdf = resultService.exportPdf(activeExam.getId());
        assertThat(csv.length).isGreaterThan(50);
        assertThat(pdf.length).isGreaterThan(200);
    }
}
