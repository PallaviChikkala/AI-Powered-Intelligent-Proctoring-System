package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.dto.AiIntegrationDto;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.JwtService;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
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
class ComprehensiveProctoringIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository examAttemptRepository;
    @Autowired private IdVerificationRepository idVerificationRepository;
    @Autowired private ViolationRepository violationRepository;
    @Autowired private MasterSheetBatchRepository masterSheetBatchRepository;
    @Autowired private PreExamCheckStateRepository preExamCheckStateRepository;

    private String bearerForEmail(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private byte[] buildSampleWorkbook() throws Exception {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Cohort");
            // Reordered columns + extra column
            Row h = sheet.createRow(0);
            h.createCell(0).setCellValue("CGPA");
            h.createCell(1).setCellValue("Email Address");
            h.createCell(2).setCellValue("PWD Status");
            h.createCell(3).setCellValue("Roll Number");
            h.createCell(4).setCellValue("Student Name");
            h.createCell(5).setCellValue("Gender");
            h.createCell(6).setCellValue("Branch");
            h.createCell(7).setCellValue("Placement Club");

            // Valid row 1
            Row r1 = sheet.createRow(1);
            r1.createCell(0).setCellValue("8.80");
            r1.createCell(1).setCellValue("meera.k@student.university.edu");
            r1.createCell(2).setCellValue("Yes");
            r1.createCell(3).setCellValue("UNI2026CS099");
            r1.createCell(4).setCellValue("Meera Krishnan");
            r1.createCell(5).setCellValue("Female");
            r1.createCell(6).setCellValue("Computer Science & Engineering");
            r1.createCell(7).setCellValue("IEEE");

            // Duplicate email row 2
            Row r2 = sheet.createRow(2);
            r2.createCell(0).setCellValue("8.10");
            r2.createCell(1).setCellValue("meera.k@student.university.edu");
            r2.createCell(2).setCellValue("No");
            r2.createCell(3).setCellValue("UNI2026CS100");
            r2.createCell(4).setCellValue("Duplicate Email Student");
            r2.createCell(5).setCellValue("Male");
            r2.createCell(6).setCellValue("Computer Science & Engineering");

            // Invalid email + out-of-range CGPA row 3
            Row r3 = sheet.createRow(3);
            r3.createCell(0).setCellValue("12.5");
            r3.createCell(1).setCellValue("not-an-email");
            r3.createCell(2).setCellValue("No");
            r3.createCell(3).setCellValue("UNI2026CS101");
            r3.createCell(4).setCellValue("Bad Data Student");
            r3.createCell(5).setCellValue("Female");
            r3.createCell(6).setCellValue("Information Technology");

            wb.write(bos);
            return bos.toByteArray();
        }
    }

    @Test
    void rbacAndAuthenticationEnforcementWorks() throws Exception {
        // Unauthenticated requests to protected endpoints return 401
        mockMvc.perform(get("/api/admin/dashboard"))
                .andExpect(status().isUnauthorized());

        String studentToken = bearerForEmail("aarav.sharma@student.university.edu");
        String officerToken = bearerForEmail("tap@nitandhra.ac.in");

        // Student cannot access officer endpoints (403)
        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", studentToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/auth/officer/invite")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Test\",\"email\":\"t@uni.edu\",\"department\":\"CS\"}"))
                .andExpect(status().isForbidden());

        // Officer login with tap@nitandhra.ac.in works and omits employeeId
        mockMvc.perform(post("/api/auth/officer/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"tap@nitandhra.ac.in\",\"password\":\"Officer@123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value("tap@nitandhra.ac.in"))
                .andExpect(jsonPath("$.data.role").value("OFFICER"))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.employeeId").doesNotExist());

        // Removed/legacy officer emails cannot log in
        mockMvc.perform(post("/api/auth/officer/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"rajeshwar.rao@university.edu\",\"password\":\"Officer@123\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/auth/officer/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ananya.kulkarni@university.edu\",\"password\":\"Officer@123\"}"))
                .andExpect(status().isBadRequest());

        // Officer list returns exactly 1 officer with S.No. 1 and omits employeeCode
        mockMvc.perform(get("/api/admin/officers").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].serialNumber").value(1))
                .andExpect(jsonPath("$.data[0].email").value("tap@nitandhra.ac.in"))
                .andExpect(jsonPath("$.data[0].employeeCode").doesNotExist())
                .andExpect(jsonPath("$.data[0].employee_code").doesNotExist());

        // Student cannot access another student's data (Diya id vs Aarav id)
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        mockMvc.perform(get("/api/students/" + diya.getId()).header("Authorization", studentToken))
                .andExpect(status().isForbidden());

        // Officer can access admin dashboard & branch filters
        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        mockMvc.perform(get("/api/students/branches").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    void masterSheetExcelValidationBatchActivationAndStudentAuthWork() throws Exception {
        String officerToken = bearerForEmail("tap@nitandhra.ac.in");

        // Reject missing-column workbook
        try (Workbook badWb = new XSSFWorkbook(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            Sheet s = badWb.createSheet();
            Row h = s.createRow(0);
            h.createCell(0).setCellValue("Student Name");
            badWb.write(bos);
            MockMultipartFile badFile = new MockMultipartFile(
                    "file", "bad.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bos.toByteArray()
            );
            mockMvc.perform(multipart("/api/master-sheets/upload").file(badFile).header("Authorization", officerToken))
                    .andExpect(status().isBadRequest());
        }

        // Upload valid workbook with reordered columns, duplicates, invalid rows
        MockMultipartFile xlsxFile = new MockMultipartFile(
                "file",
                "cohort_2026.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildSampleWorkbook()
        );
        MvcResult stageRes = mockMvc.perform(multipart("/api/master-sheets/upload")
                        .file(xlsxFile)
                        .param("batchName", "Test Staging Cohort")
                        .param("activateImmediately", "false")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalRows").value(3))
                .andExpect(jsonPath("$.data.validRows").value(1))
                .andExpect(jsonPath("$.data.duplicateRows").value(1))
                .andExpect(jsonPath("$.data.invalidRows").value(1))
                .andReturn();

        Long batchId = objectMapper.readTree(stageRes.getResponse().getContentAsString())
                .path("data").path("batchId").asLong();

        Long previousActiveBatchId = masterSheetBatchRepository
                .findFirstByStatusOrderByActivatedAtDesc(BatchStatus.ACTIVE)
                .map(MasterSheetBatch::getId)
                .orElse(null);
        List<Long> previouslyActiveStudentIds = studentRepository.findAll().stream()
                .filter(s -> Boolean.TRUE.equals(s.getActive()))
                .map(Student::getId)
                .toList();

        try {
            // Activate batch transactionally with required officer password verification
            mockMvc.perform(post("/api/master-sheets/" + batchId + "/activate")
                            .header("Authorization", officerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"officerPassword\":\"Officer@123\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.data.savedRows").value(1));

            // Reject registration of student NOT in active master sheet
            mockMvc.perform(post("/api/auth/student/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"fullName\":\"Outsider\",\"studentCode\":\"OUT999\",\"email\":\"outsider@gmail.com\",\"department\":\"CS\",\"password\":\"Secret123\"}"))
                    .andExpect(status().isForbidden());

            // Reject registration with mismatched student code for active master-sheet email
            mockMvc.perform(post("/api/auth/student/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"fullName\":\"Meera Krishnan\",\"studentCode\":\"WRONG999\",\"email\":\"meera.k@student.university.edu\",\"department\":\"CS\",\"password\":\"Secret123\"}"))
                    .andExpect(status().isForbidden());

            // Provisioned master-sheet student logs in immediately with email + prefix before '@'
            mockMvc.perform(post("/api/auth/student/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"meera.k@student.university.edu\",\"password\":\"meera.k\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.data.role").value("STUDENT"))
                    .andExpect(jsonPath("$.data.mustChangePassword").value(true));

            // Login succeeds and student changes initial temporary password
            String meeraToken = bearerForEmail("meera.k@student.university.edu");
            mockMvc.perform(post("/api/auth/student/change-password")
                            .header("Authorization", meeraToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"currentPassword\":\"meera.k\",\"newPassword\":\"MeeraStrong@2026\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true));

            // New password works and old temporary prefix password no longer works
            mockMvc.perform(post("/api/auth/student/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"meera.k@student.university.edu\",\"password\":\"MeeraStrong@2026\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.mustChangePassword").value(false));

            mockMvc.perform(post("/api/auth/student/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"meera.k@student.university.edu\",\"password\":\"meera.k\"}"))
                    .andExpect(status().isBadRequest());

            // Student absent from the newly activated authoritative Master Sheet is blocked strictly
            mockMvc.perform(post("/api/auth/student/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"aarav.sharma@student.university.edu\",\"password\":\"Student@123\"}"))
                    .andExpect(status().isForbidden());

            // Protected student API also rejects revoked student token
            String revokedAaravToken = bearerForEmail("aarav.sharma@student.university.edu");
            mockMvc.perform(get("/api/examinations").header("Authorization", revokedAaravToken))
                    .andExpect(status().isUnauthorized());

            // Officer cannot log in via student login endpoint
            mockMvc.perform(post("/api/auth/student/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"tap@nitandhra.ac.in\",\"password\":\"Officer@123\"}"))
                    .andExpect(status().isBadRequest());

            // Unrecognized email cannot log in via student login endpoint
            mockMvc.perform(post("/api/auth/student/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"unknown.person@gmail.com\",\"password\":\"unknown.person\"}"))
                    .andExpect(status().isBadRequest());

            // Re-activating same batch preserves Meera's changed password (does NOT reset it)
            mockMvc.perform(post("/api/master-sheets/" + batchId + "/activate")
                            .header("Authorization", officerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"officerPassword\":\"Officer@123\"}"))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/auth/student/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"meera.k@student.university.edu\",\"password\":\"MeeraStrong@2026\"}"))
                    .andExpect(status().isOk());

            // Student self-registration is disabled even for already-provisioned master-sheet students (403 Forbidden)
            mockMvc.perform(post("/api/auth/student/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"fullName\":\"Meera Krishnan\",\"studentCode\":\"UNI2026CS099\",\"email\":\"meera.k@student.university.edu\",\"department\":\"Computer Science & Engineering\",\"password\":\"Secret123\"}"))
                    .andExpect(status().isForbidden());
        } finally {
            // Restore original seeded active batch and student accounts for sibling tests
            if (previousActiveBatchId != null) {
                mockMvc.perform(post("/api/master-sheets/" + previousActiveBatchId + "/activate")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"officerPassword\":\"Officer@123\"}"));
            }
            for (Long sid : previouslyActiveStudentIds) {
                studentRepository.findById(sid).ifPresent(s -> {
                    s.setActive(true);
                    studentRepository.save(s);
                });
                userAccountRepository.findByStudentId(sid).ifPresent(acc -> {
                    acc.setActive(true);
                    acc.setEmailVerified(true);
                    userAccountRepository.save(acc);
                });
            }
        }
    }

    @Test
    void eligibilityFilteringBackendEnforcementExamLifecycleIdVerificationAndGradingWork() throws Exception {
        String officerToken = bearerForEmail("tap@nitandhra.ac.in");
        String diyaToken = bearerForEmail("diya.nair@student.university.edu");
        String aaravToken = bearerForEmail("aarav.sharma@student.university.edu");

        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        Student aarav = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow();

        // Filter: Female + Non-PWD + minCgpa 9.0 -> matches Diya, excludes Aarav
        mockMvc.perform(get("/api/students/filter")
                        .param("gender", "Female")
                        .param("pwd", "false")
                        .param("minCgpa", "9.0")
                        .param("active", "true")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.studentCode=='UNI2026CS002')]").exists())
                .andExpect(jsonPath("$.data[?(@.studentCode=='UNI2026CS001')]").doesNotExist());

        // Create CHECKBOXES, TRUE_FALSE, and SHORT_ANSWER questions
        MvcResult cbRes = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                              "subject": "Algorithms",
                              "topic": "Sorting",
                              "difficulty": "MEDIUM",
                              "questionType": "CHECKBOXES",
                              "questionText": "Select all O(n log n) comparison sorts:",
                              "marks": 4,
                              "options": [
                                {"optionLabel": "A", "optionText": "Merge Sort", "isCorrect": true},
                                {"optionLabel": "B", "optionText": "Heap Sort", "isCorrect": true},
                                {"optionLabel": "C", "optionText": "Bubble Sort", "isCorrect": false}
                              ]
                            }
                        """))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode cbNode = objectMapper.readTree(cbRes.getResponse().getContentAsString()).path("data");
        long cbQId = cbNode.path("id").asLong();
        long cbOpt1 = cbNode.path("options").get(0).path("id").asLong();
        long cbOpt2 = cbNode.path("options").get(1).path("id").asLong();

        MvcResult tfRes = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                              "subject": "Algorithms",
                              "topic": "Complexity",
                              "difficulty": "EASY",
                              "questionType": "TRUE_FALSE",
                              "questionText": "Binary search requires a sorted array.",
                              "correctBooleanAnswer": true,
                              "marks": 2
                            }
                        """))
                .andExpect(status().isCreated())
                .andReturn();
        long tfQId = objectMapper.readTree(tfRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        MvcResult saRes = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                              "subject": "Algorithms",
                              "topic": "Hashing",
                              "difficulty": "MEDIUM",
                              "questionType": "SHORT_ANSWER",
                              "questionText": "Explain collision resolution in hash tables.",
                              "expectedAnswer": "Chaining or open addressing resolves collisions.",
                              "marks": 4
                            }
                        """))
                .andExpect(status().isCreated())
                .andReturn();
        long saQId = objectMapper.readTree(saRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        // Create exam assigned ONLY to Diya with auto-release=false & tabSwitchPolicy=AUTO_SUBMIT (max 2)
        String startIso = LocalDateTime.now().minusMinutes(5).withNano(0).toString();
        String endIso = LocalDateTime.now().plusHours(2).withNano(0).toString();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "INT-TEST-01"),
                                Map.entry("title", "Integration Multi-Type Assessment"),
                                Map.entry("subject", "Algorithms"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 5),
                                Map.entry("startTime", startIso),
                                Map.entry("endTime", endIso),
                                Map.entry("requireIdVerification", true),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", true),
                                Map.entry("tabSwitchPolicy", "AUTO_SUBMIT"),
                                Map.entry("maxTabSwitches", 2),
                                Map.entry("releaseResultsAutomatically", false),
                                Map.entry("questionIds", List.of(cbQId, tfQId, saQId)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        // Publish and activate exam
        mockMvc.perform(post("/api/examinations/" + examId + "/publish?activateNow=true")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Ineligible student (Aarav) is rejected from viewing & starting the exam (403)
        mockMvc.perform(get("/api/examinations/" + examId).header("Authorization", aaravToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", aaravToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"examinationId\":" + examId + ",\"studentId\":" + aarav.getId() + ",\"screenShareActive\":true,\"instructionsAgreed\":true}"))
                .andExpect(status().isForbidden());

        // Eligible student (Diya) initializes mandatory screen sharing
        MvcResult ssStart = mockMvc.perform(post("/api/proctoring/screen-share/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"examinationId\":" + examId + ",\"displaySurface\":\"monitor\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn();
        String ssToken = objectMapper.readTree(ssStart.getResponse().getContentAsString()).path("data").path("sessionToken").asText();

        // Screen share interrupt deduplication (2 calls -> interruptionCount stays 1)
        mockMvc.perform(post("/api/proctoring/screen-share/" + ssToken + "/interrupt")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Track stopped\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.interruptionCount").value(1));
        mockMvc.perform(post("/api/proctoring/screen-share/" + ssToken + "/interrupt")
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.interruptionCount").value(1));

        // Recover sharing before starting
        mockMvc.perform(post("/api/proctoring/screen-share/" + ssToken + "/recover")
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Backend blocks exam start BEFORE Email OTP verification (even if frontend sends idVerified=true)
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId(),
                                "idVerified", true,
                                "screenShareActive", true,
                                "screenShareSessionToken", ssToken,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isBadRequest());

        // Camera check is also blocked before Email OTP verification
        mockMvc.perform(post("/api/proctoring/pre-exam/camera-check")
                        .param("examinationId", String.valueOf(examId))
                        .header("Authorization", diyaToken))
                .andExpect(status().isBadRequest());

        // Mark OTP verified on backend state for Diya + exam and verify start succeeds
        PreExamCheckState otpState = preExamCheckStateRepository.findByStudentIdAndExaminationId(diya.getId(), examId)
                .orElseGet(() -> {
                    PreExamCheckState s = new PreExamCheckState();
                    s.setStudent(diya);
                    s.setExamination(examinationRepository.findById(examId).orElseThrow());
                    return s;
                });
        otpState.setOtpVerified(true);
        otpState.setOtpVerifiedAt(LocalDateTime.now());
        otpState.setIdVerified(true);
        preExamCheckStateRepository.save(otpState);

        // Start exam attempt after Email OTP verification
        MvcResult attRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId(),
                                "idVerified", true,
                                "screenShareActive", true,
                                "screenShareSessionToken", ssToken,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questions.length()").value(3))
                .andReturn();
        long attemptId = objectMapper.readTree(attRes.getResponse().getContentAsString()).path("data").path("attemptId").asLong();

        // Save answers: Checkboxes (2 correct), True/False (true), Short Answer
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":" + cbQId + ",\"selectedOptionIds\":[" + cbOpt1 + "," + cbOpt2 + "]}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":" + tfQId + ",\"submittedBooleanAnswer\":true}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":" + saQId + ",\"submittedTextAnswer\":\"Separate chaining with linked lists.\"}"))
                .andExpect(status().isOk());

        // Tab switch #1 (below limit 2 -> warns, stays IN_PROGRESS)
        mockMvc.perform(post("/api/proctoring/tab-switches")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attemptId\":" + attemptId + ",\"examinationId\":" + examId + ",\"durationSeconds\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoSubmitted").value(false))
                .andExpect(jsonPath("$.data.incidentNumber").value(1));

        // Advance past the intentional 2-second burst-deduplication window so switch #2 is a distinct incident
        Thread.sleep(2200L);

        // Tab switch #2 (reaches configured limit 2 -> AUTO_SUBMITTED!)
        mockMvc.perform(post("/api/proctoring/tab-switches")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attemptId\":" + attemptId + ",\"examinationId\":" + examId + ",\"durationSeconds\":6}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoSubmitted").value(true))
                .andExpect(jsonPath("$.data.incidentNumber").value(2));

        // Attempt is now locked: further answer edits rejected
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":" + tfQId + ",\"submittedBooleanAnswer\":false}"))
                .andExpect(status().isConflict());

        // Unreleased results must NOT be visible to student before officer releases them
        MvcResult stuResHidden = mockMvc.perform(get("/api/results/student/" + diya.getId())
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(stuResHidden.getResponse().getContentAsString()).doesNotContain("INT-TEST-01");

        // Officer inspects report & grades subjective answer (+3 marks -> 4+2+3 = 9/10)
        MvcResult ansRes = mockMvc.perform(get("/api/results/attempt/" + attemptId + "/answers")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode ansArray = objectMapper.readTree(ansRes.getResponse().getContentAsString()).path("data");
        long saAnswerId = -1;
        for (JsonNode n : ansArray) {
            if ("SHORT_ANSWER".equals(n.path("questionType").asText())) {
                saAnswerId = n.path("answerId").asLong();
            }
        }
        assertThat(saAnswerId).isPositive();

        mockMvc.perform(patch("/api/results/attempt/" + attemptId + "/answers/" + saAnswerId + "/grade")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"marksAwarded\":3,\"evaluatorRemarks\":\"Good concise answer.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.marksAwarded").value(3));

        // Officer releases exam results -> now Diya sees 9/10 (90%)
        mockMvc.perform(post("/api/results/exam/" + examId + "/publication?status=PUBLISHED")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/results/student/" + diya.getId())
                        .header("Authorization", diyaToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.examCode=='INT-TEST-01')].obtainedMarks").value(9));

        // Officer cohort report verifies attendance counts & tab/screen incidents
        mockMvc.perform(get("/api/results/exam/" + examId + "/report")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligibleCount").value(1))
                .andExpect(jsonPath("$.data.autoSubmittedCount").value(1))
                .andExpect(jsonPath("$.data.rows[0].tabSwitchCount").value(2));
    }

    @Test
    void expiredExamTimerAutoSubmitsOnSessionAccessOrSave() throws Exception {
        String officerToken = bearerForEmail("tap@nitandhra.ac.in");
        String diyaToken = bearerForEmail("diya.nair@student.university.edu");
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        Question anyQ = questionRepository.findAll().get(0);

        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "EXPIRE-TEST-01"),
                                Map.entry("title", "Timer Auto-Submit Test"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 5),
                                Map.entry("startTime", LocalDateTime.now().minusMinutes(10).withNano(0).toString()),
                                Map.entry("endTime", LocalDateTime.now().plusHours(1).withNano(0).toString()),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(anyQ.getId())),
                                Map.entry("eligibleStudentIds", List.of(diya.getId()))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(post("/api/examinations/" + examId + "/publish?activateNow=true")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk());

        MvcResult attRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"examinationId\":" + examId + ",\"studentId\":" + diya.getId() + ",\"instructionsAgreed\":true}"))
                .andExpect(status().isOk())
                .andReturn();
        long attemptId = objectMapper.readTree(attRes.getResponse().getContentAsString()).path("data").path("attemptId").asLong();

        // Simulate deadline expiry in DB (as if client disconnected until after deadline)
        ExamAttempt attempt = examAttemptRepository.findById(attemptId).orElseThrow();
        attempt.setExpiresAt(LocalDateTime.now().minusSeconds(10));
        examAttemptRepository.save(attempt);

        // Save answer after deadline -> auto-submits & returns TIME_EXPIRED
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"questionId\":" + anyQ.getId() + "}"))
                .andExpect(status().isBadRequest());

        ExamAttempt reloaded = examAttemptRepository.findById(attemptId).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(AttemptStatus.AUTO_SUBMITTED);
        assertThat(reloaded.getSubmissionReason()).isEqualTo("TIME_EXPIRED");
    }

    @Test
    void idVerificationOcrMismatchAndConfidenceAreEnforced() throws Exception {
        String officerToken = bearerForEmail("tap@nitandhra.ac.in");
        Student aarav = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow();

        IdVerification v = new IdVerification();
        v.setStudent(aarav);
        v.setIdCardImageUrl("/uploads/id-cards/test-id.png");
        v.setStorageProvider("LOCAL");
        v.setCaptureMethod("CAMERA");
        v = idVerificationRepository.save(v);

        // Mismatched student code must mark FAILED even if callback recommends VERIFIED
        AiIntegrationDto.IdVerificationCallback mismatch = new AiIntegrationDto.IdVerificationCallback();
        mismatch.setVerificationId(v.getId());
        mismatch.setExtractedStudentCode("UNI9999XX999");
        mismatch.setConfidenceScore(new BigDecimal("95.00"));
        mismatch.setRecommendedStatus(VerificationStatus.VERIFIED);
        mismatch.setRemarks("Test mismatch");

        mockMvc.perform(post("/api/integration/ai/id-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mismatch)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"));

        // Matching student code with insufficient confidence -> RETRY_REQUIRED
        mismatch.setExtractedStudentCode(aarav.getStudentCode());
        mismatch.setConfidenceScore(new BigDecimal("52.00"));
        mockMvc.perform(post("/api/integration/ai/id-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mismatch)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RETRY_REQUIRED"));

        // Matching code + high confidence -> VERIFIED
        mismatch.setConfidenceScore(new BigDecimal("91.50"));
        mockMvc.perform(post("/api/integration/ai/id-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(mismatch)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VERIFIED"));

        // Officer can also review queue
        mockMvc.perform(get("/api/id-verification").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }
}
