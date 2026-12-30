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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.*;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@TestPropertySource(properties = {
        "app.proctoring.require-face-verification=true",
        "app.proctoring.max-face-verification-attempts=3"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class UniProctorWorkflowRequirementsTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private AdminRepository adminRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExamQuestionRepository examQuestionRepository;
    @Autowired private PreExamCheckStateRepository preExamCheckStateRepository;
    @Autowired private ExamAttemptRepository examAttemptRepository;
    @Autowired private FaceVerificationLogRepository faceVerificationLogRepository;
    @Autowired private MasterSheetBatchRepository masterSheetBatchRepository;
    @Autowired private MasterSheetRecordRepository masterSheetRecordRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private String unlockOfficerMasterSheet(String officerBearer, String officerEmail) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(officerEmail).orElseThrow();
        return jwtService.generateMasterSheetAccessToken(acc.getId(), acc.getEmail(), 900_000L);
    }

    private byte[] createValidPngBytes(Color color) throws Exception {
        BufferedImage img = new BufferedImage(80, 80, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 80, 80);
        g.setColor(Color.WHITE);
        g.fillOval(20, 20, 40, 40);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private Examination createExamWithFiveQuestions(String code) {
        LocalDateTime now = LocalDateTime.now();
        Examination exam = new Examination();
        exam.setExamCode(code);
        exam.setTitle("Test Exam " + code);
        exam.setSubject("CS");
        exam.setDepartmentScope("ALL");
        exam.setDurationMinutes(30);
        exam.setTotalMarks(5);
        exam.setPassingMarks(2);
        exam.setStartTime(now.minusMinutes(10));
        exam.setEndTime(now.plusHours(1));
        exam.setStatus(ExamStatus.ACTIVE);
        exam.setRequireIdVerification(true);
        exam.setRequireCamera(true);
        exam.setRequireMicrophone(true);
        exam.setRequireScreenShare(true);
        exam = examinationRepository.save(exam);

        for (int i = 1; i <= 5; i++) {
            Question q = new Question();
            q.setSubject("CS");
            q.setTopic("Topic " + i);
            q.setDifficulty(DifficultyLevel.MEDIUM);
            q.setQuestionType(QuestionType.MCQ);
            q.setQuestionText("Exact question number " + i + " text?");
            q.setMarks(1);
            q.setSourceType(QuestionSourceType.MANUAL);
            q.setApprovalStatus(ApprovalStatus.APPROVED);
            q.setSourceDocumentName("InternalUnit" + i + ".pdf");
            q = questionRepository.save(q);

            List<QuestionOption> opts = new ArrayList<>();
            for (int o = 0; o < 4; o++) {
                QuestionOption opt = new QuestionOption();
                opt.setQuestion(q);
                opt.setOptionLabel(String.valueOf((char) ('A' + o)));
                opt.setOptionText("Option " + (char) ('A' + o) + " for Q" + i);
                opt.setIsCorrect(o == 0);
                opt.setSortOrder(o);
                opts.add(opt);
            }
            q.setOptions(opts);
            questionRepository.save(q);

            ExamQuestion eq = new ExamQuestion();
            eq.setExamination(exam);
            eq.setQuestion(q);
            eq.setQuestionOrder(i);
            eq.setMarksOverride(1);
            examQuestionRepository.save(eq);
        }
        return exam;
    }

    private PreExamCheckState seedFourSteps(Student student, Examination exam, boolean instructionsAgreed, boolean faceVerified) {
        LocalDateTime now = LocalDateTime.now();
        PreExamCheckState pre = preExamCheckStateRepository
                .findByStudentIdAndExaminationId(student.getId(), exam.getId())
                .orElseGet(PreExamCheckState::new);
        pre.setStudent(student);
        pre.setExamination(exam);
        pre.setIdVerified(true);
        pre.setOtpVerified(true);
        pre.setOtpVerifiedAt(now);
        pre.setCameraVerified(true);
        pre.setCameraVerifiedAt(now);
        pre.setMicVerified(true);
        pre.setMicVerifiedAt(now);
        pre.setScreenShareVerified(true);
        pre.setScreenShareVerifiedAt(now);
        pre.setInstructionsAgreed(instructionsAgreed);
        pre.setInstructionsAgreedAt(instructionsAgreed ? now : null);
        pre.setFaceVerified(faceVerified);
        pre.setFaceVerifiedAt(faceVerified ? now : null);
        pre.setFaceVerificationStatus(faceVerified ? "OFFICER_APPROVED" : "NOT_STARTED");
        return preExamCheckStateRepository.save(pre);
    }

    @Test
    void testA_preventsResumingSubmittedAutoSubmittedAndTerminatedAttempts() throws Exception {
        Student student = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow();
        String studentToken = bearerFor(student.getEmail());

        // Manual submit
        Examination manualExam = createExamWithFiveQuestions("FIN-MAN-1");
        seedFourSteps(student, manualExam, true, true);
        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", manualExam.getId(),
                                "studentId", student.getId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode startData = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data");
        long attemptId = startData.path("attemptId").asLong();
        long firstQuestionId = startData.path("questions").get(0).path("questionId").asLong();

        mockMvc.perform(post("/api/exam-attempts/" + attemptId + "/submit")
                        .header("Authorization", studentToken))
                .andExpect(status().isOk());

        // Attempt to start again -> 409 Conflict
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", manualExam.getId(),
                                "studentId", student.getId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isConflict());

        // Attempt to modify answer after submission -> 409 Conflict
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", firstQuestionId,
                                "markedForReview", true
                        ))))
                .andExpect(status().isConflict());

        // Direct session GET returns NO active questions for finalized attempt
        MvcResult sessionAfter = mockMvc.perform(get("/api/exam-attempts/" + attemptId)
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode afterData = objectMapper.readTree(sessionAfter.getResponse().getContentAsString()).path("data");
        assertThat(afterData.path("status").asText()).isEqualTo("SUBMITTED");
        assertThat(afterData.path("questions")).isEmpty();

        // TERMINATED attempt MUST also be permanently blocked everywhere
        Examination termExam = createExamWithFiveQuestions("FIN-TERM-1");
        ExamAttempt termAttempt = new ExamAttempt();
        termAttempt.setExamination(termExam);
        termAttempt.setStudent(student);
        termAttempt.setStatus(AttemptStatus.TERMINATED);
        termAttempt.setStartedAt(LocalDateTime.now().minusMinutes(5));
        termAttempt.setSubmittedAt(LocalDateTime.now().minusMinutes(1));
        termAttempt.setExpiresAt(LocalDateTime.now().plusMinutes(25));
        termAttempt.setSubmissionReason("ADMIN_TERMINATED");
        termAttempt = examAttemptRepository.save(termAttempt);

        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", termExam.getId(),
                                "studentId", student.getId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/proctoring/pre-exam/instructions/agree")
                        .header("Authorization", studentToken)
                        .param("examinationId", String.valueOf(termExam.getId())))
                .andExpect(status().isConflict());

        MvcResult listRes = mockMvc.perform(get("/api/examinations/student/" + student.getId())
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode examsArr = objectMapper.readTree(listRes.getResponse().getContentAsString()).path("data");
        boolean foundTerminated = false;
        for (JsonNode node : examsArr) {
            if (node.path("id").asLong() == termExam.getId()) {
                assertThat(node.path("attemptStatus").asText()).isEqualTo("TERMINATED");
                foundTerminated = true;
            }
        }
        assertThat(foundTerminated).isTrue();
    }

    @Test
    void testB_randomizesQuestionOrderPerStudentAndPreservesOrderAndReviewMapping() throws Exception {
        Examination exam = createExamWithFiveQuestions("RAND-5Q-1");
        List<Student> students = studentRepository.findAll().stream()
                .filter(s -> Boolean.TRUE.equals(s.getActive()))
                .limit(5)
                .toList();
        assertThat(students.size()).isGreaterThanOrEqualTo(2);

        Set<List<Long>> distinctOrders = new HashSet<>();
        Long sampleAttemptId = null;
        String sampleToken = null;
        List<Long> sampleInitialOrder = null;
        Long sampleQId = null;
        Long sampleCorrectOptId = null;

        for (Student s : students) {
            seedFourSteps(s, exam, true, true);
            String token = bearerFor(s.getEmail());
            MvcResult res = mockMvc.perform(post("/api/exam-attempts/start")
                            .header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "examinationId", exam.getId(),
                                    "studentId", s.getId(),
                                    "idVerified", true,
                                    "cameraActive", true,
                                    "microphoneActive", true,
                                    "screenShareActive", true,
                                    "instructionsAgreed", true
                            ))))
                    .andExpect(status().isOk())
                    .andReturn();

            JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
            JsonNode qs = data.path("questions");
            assertThat(qs.size()).isEqualTo(5);

            List<Long> order = new ArrayList<>();
            for (JsonNode q : qs) {
                order.add(q.path("questionId").asLong());
                // Internal source document MUST never leak to student exam payload
                assertThat(q.has("sourceDocumentName")).isFalse();
                assertThat(q.path("options").size()).isEqualTo(4);
                // Answer key MUST never leak to student exam payload
                for (JsonNode o : q.path("options")) {
                    assertThat(o.has("isCorrect")).isFalse();
                }
            }
            distinctOrders.add(order);

            long attId = data.path("attemptId").asLong();
            ExamAttempt att = examAttemptRepository.findById(attId).orElseThrow();
            assertThat(att.getQuestionOrderJson()).isNotBlank();

            // Refresh must return the EXACT same order
            MvcResult refreshRes = mockMvc.perform(get("/api/exam-attempts/" + attId)
                            .header("Authorization", token))
                    .andExpect(status().isOk())
                    .andReturn();
            List<Long> refreshedOrder = new ArrayList<>();
            for (JsonNode q : objectMapper.readTree(refreshRes.getResponse().getContentAsString()).path("data").path("questions")) {
                refreshedOrder.add(q.path("questionId").asLong());
            }
            assertThat(refreshedOrder).isEqualTo(order);

            if (sampleAttemptId == null) {
                sampleAttemptId = attId;
                sampleToken = token;
                sampleInitialOrder = order;
                sampleQId = qs.get(0).path("questionId").asLong();
                sampleCorrectOptId = qs.get(0).path("options").get(0).path("id").asLong();
            }
        }

        assertThat(distinctOrders.size()).isGreaterThan(1);

        // Save answer using original questionId and verify officer review maps correctly
        mockMvc.perform(put("/api/exam-attempts/" + sampleAttemptId + "/answer")
                        .header("Authorization", sampleToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", sampleQId,
                                "selectedOptionId", sampleCorrectOptId
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/exam-attempts/" + sampleAttemptId + "/submit")
                        .header("Authorization", sampleToken))
                .andExpect(status().isOk());

        Admin officer = adminRepository.findAll().stream().findFirst().orElseThrow();
        String officerToken = bearerFor(officer.getEmail());
        MvcResult revRes = mockMvc.perform(get("/api/results/attempt/" + sampleAttemptId + "/review")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode reviewQs = objectMapper.readTree(revRes.getResponse().getContentAsString()).path("data").path("questions");
        boolean matchedReview = false;
        for (JsonNode rq : reviewQs) {
            if (rq.path("questionId").asLong() == sampleQId) {
                assertThat(rq.path("outcomeStatus").asText()).isEqualTo("CORRECT");
                matchedReview = true;
            }
        }
        assertThat(matchedReview).isTrue();
        assertThat(sampleInitialOrder).hasSize(5);
    }

    @Test
    void testD_E_F_fiveStepWorkflowBulkPhotosAndFaceVerificationOfficerReview() throws Exception {
        Student student = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow();
        String studentToken = bearerFor(student.getEmail());
        Admin officer = adminRepository.findAll().stream().findFirst().orElseThrow();
        String officerToken = bearerFor(officer.getEmail());
        String msToken = unlockOfficerMasterSheet(officerToken, officer.getEmail());

        Examination exam = createExamWithFiveQuestions("FIVE-STEP-1");

        // Current intended workflow: students MUST review & agree to instructions FIRST (before Steps 1-4).
        // Agreeing succeeds, persists timestamp, and does NOT create an attempt/timer yet.
        MvcResult earlyAgreeRes = mockMvc.perform(post("/api/proctoring/pre-exam/instructions/agree")
                        .header("Authorization", studentToken)
                        .param("examinationId", String.valueOf(exam.getId())))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode earlyAgreeData = objectMapper.readTree(earlyAgreeRes.getResponse().getContentAsString()).path("data");
        assertThat(earlyAgreeData.path("instructionsAgreed").asBoolean()).isTrue();
        assertThat(earlyAgreeData.path("instructionsAgreedAt").asText()).isNotBlank();
        assertThat(examAttemptRepository.findTopByExaminationIdAndStudentIdOrderByAttemptNumberDesc(exam.getId(), student.getId())).isEmpty();

        // Starting exam after agreeing instructions ONLY (without Steps 1-4 / face verification) MUST be rejected (400)
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", exam.getId(),
                                "studentId", student.getId(),
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isBadRequest());

        // Seed Steps 1-4 only (NOT face-verified)
        seedFourSteps(student, exam, false, false);

        // Agreeing again remains idempotent and does NOT create an attempt/timer yet
        MvcResult agreeRes = mockMvc.perform(post("/api/proctoring/pre-exam/instructions/agree")
                        .header("Authorization", studentToken)
                        .param("examinationId", String.valueOf(exam.getId())))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode agreeData = objectMapper.readTree(agreeRes.getResponse().getContentAsString()).path("data");
        assertThat(agreeData.path("instructionsAgreed").asBoolean()).isTrue();
        assertThat(agreeData.path("instructionsAgreedAt").asText()).isNotBlank();
        assertThat(examAttemptRepository.findTopByExaminationIdAndStudentIdOrderByAttemptNumberDesc(exam.getId(), student.getId())).isEmpty();

        // Starting exam WITHOUT face verification MUST be rejected (403 Forbidden)
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", exam.getId(),
                                "studentId", student.getId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isForbidden());

        // Live face verification with NO official photo returns exact message and NO similarityScore
        MockMultipartFile liveCapture = new MockMultipartFile("file", "live.png", "image/png", createValidPngBytes(Color.BLUE));
        MvcResult noPhotoRes = mockMvc.perform(multipart("/api/face-verification/verify")
                        .file(liveCapture)
                        .param("examinationId", String.valueOf(exam.getId()))
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode npData = objectMapper.readTree(noPhotoRes.getResponse().getContentAsString()).path("data");
        assertThat(npData.path("verified").asBoolean()).isFalse();
        assertThat(npData.path("status").asText()).isEqualTo("NO_OFFICIAL_PHOTO");
        assertThat(npData.path("message").asText())
                .isEqualTo("Your official photograph is not available. Please contact the examination officer.");
        assertThat(npData.has("similarityScore")).isFalse();

        // Student MUST NOT be able to access officer student-photo APIs
        mockMvc.perform(get("/api/student-photos/status")
                        .header("Authorization", studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/student-photos/" + student.getStudentCode() + "/image")
                        .header("Authorization", studentToken))
                .andExpect(status().isForbidden());

        // Bulk upload via Officer Master Sheet photo API: valid + duplicate + unmatched + invalid
        byte[] png1 = createValidPngBytes(Color.DARK_GRAY);
        MockMultipartFile validFile = new MockMultipartFile("files", student.getStudentCode() + ".png", "image/png", png1);
        MockMultipartFile dupFile = new MockMultipartFile("files", student.getStudentCode() + ".png", "image/png", png1);
        MockMultipartFile unknownFile = new MockMultipartFile("files", "999999UNKNOWN.png", "image/png", png1);
        MockMultipartFile invalidFile = new MockMultipartFile("files", "bad.txt", "text/plain", "not an image".getBytes());

        MvcResult bulkRes = mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(validFile)
                        .file(dupFile)
                        .file(unknownFile)
                        .file(invalidFile)
                        .param("overwrite", "true")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", msToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode bulkData = objectMapper.readTree(bulkRes.getResponse().getContentAsString()).path("data");
        // Strict duplicate rule: BOTH conflicting files for the same roll number are flagged DUPLICATE (no arbitrary winner)
        assertThat(bulkData.path("uploadedCount").asInt()).isEqualTo(0);
        assertThat(bulkData.path("duplicateCount").asInt()).isEqualTo(2);
        assertThat(bulkData.path("unmatchedCount").asInt()).isEqualTo(1);
        assertThat(bulkData.path("invalidCount").asInt()).isEqualTo(1);

        // Once the officer submits an unambiguous single file for that roll number, upload succeeds
        MvcResult singleBulkRes = mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(validFile)
                        .param("overwrite", "true")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", msToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(singleBulkRes.getResponse().getContentAsString())
                .path("data").path("uploadedCount").asInt()).isEqualTo(1);

        // Officer can fetch authenticated image bytes
        mockMvc.perform(get("/api/student-photos/" + student.getStudentCode() + "/image")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk());

        // Pending reviews contains the student's unresolved verification case -> officer overrides with audit reason
        MvcResult pendingRes = mockMvc.perform(get("/api/face-verification/pending-reviews")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode pendingArr = objectMapper.readTree(pendingRes.getResponse().getContentAsString()).path("data");
        assertThat(pendingArr.size()).isGreaterThanOrEqualTo(1);
        long stateId = pendingArr.get(0).path("stateId").asLong();

        mockMvc.perform(post("/api/face-verification/" + stateId + "/review")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "approve", true,
                                "reason", "Verified in person with physical college ID card"
                        ))))
                .andExpect(status().isOk());

        assertThat(faceVerificationLogRepository.findByStudentIdAndExaminationIdOrderByCreatedAtDesc(student.getId(), exam.getId()))
                .anyMatch(l -> "OFFICER_APPROVED".equals(l.getOutcome()));

        // Now student CAN start the examination!
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", exam.getId(),
                                "studentId", student.getId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk());

        // Cleanup: Officer deletes photo
        mockMvc.perform(delete("/api/student-photos/" + student.getStudentCode())
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", msToken))
                .andExpect(status().isOk());
    }
}
