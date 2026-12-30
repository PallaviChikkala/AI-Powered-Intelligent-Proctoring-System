package com.university.proctoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.ExamResult;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.OtpVerificationToken;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.MasterSheetValidationStatus;
import com.university.proctoring.entity.enums.PublicationStatus;
import com.university.proctoring.exception.BadRequestException;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExamResultRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.MasterSheetBatchRepository;
import com.university.proctoring.repository.MasterSheetRecordRepository;
import com.university.proctoring.repository.OtpVerificationTokenRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.service.AuthService;
import com.university.proctoring.service.EmailService;
import com.university.proctoring.service.MasterSheetAuthorizationService;
import com.university.proctoring.service.MasterSheetColumnMapper;
import com.university.proctoring.service.MasterSheetService;
import com.university.proctoring.service.ResultService;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CollegeEmailOnlyAuthIntegrationTest {

    @MockitoBean private EmailService emailService;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private MasterSheetBatchRepository batchRepository;
    @Autowired private MasterSheetRecordRepository recordRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository attemptRepository;
    @Autowired private ExamResultRepository resultRepository;
    @Autowired private OtpVerificationTokenRepository otpRepository;
    @Autowired private MasterSheetAuthorizationService authzService;
    @Autowired private MasterSheetService masterSheetService;
    @Autowired private AuthService authService;
    @Autowired private ResultService resultService;

    @Test
    void columnMapperRejectsPersonalEmailOnlyAndSeparatesCollegeVsPersonal() throws Exception {
        DataFormatter fmt = new DataFormatter();
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet badSheet = wb.createSheet("PersonalOnly");
            Row hBad = badSheet.createRow(0);
            hBad.createCell(0).setCellValue("Full Name");
            hBad.createCell(1).setCellValue("Roll Number");
            hBad.createCell(2).setCellValue("Personal Email");
            assertThatThrownBy(() -> MasterSheetColumnMapper.mapHeaderRow(hBad, 0, fmt))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("Personal Email cannot be used");

            Sheet goodSheet = wb.createSheet("BothEmails");
            Row hGood = goodSheet.createRow(0);
            hGood.createCell(0).setCellValue("Full Name");
            hGood.createCell(1).setCellValue("Roll Number");
            hGood.createCell(2).setCellValue("Personal Email");
            hGood.createCell(3).setCellValue("College Email");
            MasterSheetColumnMapper.ColumnMapping mapping = MasterSheetColumnMapper.mapHeaderRow(hGood, 0, fmt);
            assertThat(mapping.getIndex(MasterSheetColumnMapper.FIELD_COLLEGE_EMAIL)).isEqualTo(3);
            assertThat(mapping.getIndex(MasterSheetColumnMapper.FIELD_PERSONAL_EMAIL)).isEqualTo(2);
        }
    }

    @Test
    void collegeEmailOnlyForLoginOtpPasswordResetAndResultNotifications() throws Exception {
        when(emailService.isSmtpConfigured()).thenReturn(true);
        when(emailService.isSmtpRequired()).thenReturn(false);

        String collegeEmail = "421001@student.nitandhra.ac.in";
        String personalEmail = "rahul.personal@gmail.com";
        String initialPass = "Secret#2026";
        String initialHash = passwordEncoder.encode(initialPass);

        for (MasterSheetBatch b : batchRepository.findByStatus(BatchStatus.ACTIVE)) {
            b.setStatus(BatchStatus.ARCHIVED);
            batchRepository.saveAndFlush(b);
        }
        authzService.invalidateCache();

        MasterSheetBatch batch = new MasterSheetBatch();
        batch.setBatchName("College Email Auth Batch");
        batch.setOriginalFilename("college_email_master.xlsx");
        batch.setStatus(BatchStatus.ACTIVE);
        batch.setActivatedAt(LocalDateTime.now());
        batch.setTotalRows(2);
        batch.setValidRows(1);
        batch.setSavedRows(1);
        batch = batchRepository.saveAndFlush(batch);

        Student student = new Student();
        student.setStudentCode("421001");
        student.setFullName("Rahul Verma");
        student.setEmail(collegeEmail);
        student.setCollegeEmail(collegeEmail);
        student.setPersonalEmail(personalEmail);
        student.setDepartment("BTech");
        student.setBranch("CSE");
        student.setMasterSheetBatchId(batch.getId());
        student.setActive(true);
        student = studentRepository.saveAndFlush(student);

        UserAccount ua = new UserAccount();
        ua.setEmail(collegeEmail);
        ua.setPasswordHash(initialHash);
        ua.setRole("STUDENT");
        ua.setFullName("Rahul Verma");
        ua.setDepartment("BTech");
        ua.setStudentId(student.getId());
        ua.setEmailVerified(true);
        ua.setActive(true);
        ua.setPasswordSetupRequired(false);
        ua.setMustChangePassword(false);
        ua = userAccountRepository.saveAndFlush(ua);

        MasterSheetRecord rec = new MasterSheetRecord();
        rec.setBatch(batch);
        rec.setRowNumber(2);
        rec.setStudentCode("421001");
        rec.setFullName("Rahul Verma");
        rec.setEmail(collegeEmail);
        rec.setCollegeEmail(collegeEmail);
        rec.setPersonalEmail(personalEmail);
        rec.setDepartment("BTech");
        rec.setBranch("CSE");
        rec.setValidationStatus(MasterSheetValidationStatus.VALID);
        rec.setLinkedStudentId(student.getId());
        recordRepository.saveAndFlush(rec);

        // Record missing College Email (Personal Email only) MUST NOT substitute Personal Email
        MasterSheetRecord noCollegeRec = new MasterSheetRecord();
        noCollegeRec.setBatch(batch);
        noCollegeRec.setRowNumber(3);
        noCollegeRec.setStudentCode("421002");
        noCollegeRec.setFullName("No College Email Student");
        noCollegeRec.setEmail("only.personal@gmail.com");
        noCollegeRec.setCollegeEmail(null);
        noCollegeRec.setPersonalEmail("only.personal@gmail.com");
        noCollegeRec.setValidationStatus(MasterSheetValidationStatus.VALID);
        assertThat(MasterSheetAuthorizationService.resolveAuthoritativeCollegeEmail(noCollegeRec)).isEmpty();

        // 1. Registered College Email + correct password -> Login successful
        mockMvc.perform(post("/api/auth/student/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", collegeEmail,
                                "password", initialPass
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // 2. Registered Personal Email + correct password -> Login REJECTED
        mockMvc.perform(post("/api/auth/student/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", personalEmail,
                                "password", initialPass
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Personal Email")));

        // 3. Unregistered College Email -> Login REJECTED
        mockMvc.perform(post("/api/auth/student/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "ghost@student.nitandhra.ac.in",
                                "password", initialPass
                        ))))
                .andExpect(status().isBadRequest());

        // 4. Incorrect password -> Login REJECTED
        mockMvc.perform(post("/api/auth/student/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", collegeEmail,
                                "password", "WrongPassword!"
                        ))))
                .andExpect(status().isBadRequest());

        // 5. Forgot Password with Personal Email -> REJECTED, no email sent
        mockMvc.perform(post("/api/auth/student/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", personalEmail))))
                .andExpect(status().isForbidden());
        verify(emailService, never()).sendOtpEmailAsync(eq(personalEmail), anyString(), anyString(), anyString());

        // 6. Forgot Password with College Email -> OTP sent ONLY to College Email
        mockMvc.perform(post("/api/auth/student/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", collegeEmail))))
                .andExpect(status().isOk());
        verify(emailService, timeout(5000).times(1))
                .sendOtpEmailAsync(eq(collegeEmail), eq("Rahul Verma"), anyString(), eq("Password Reset"));
        verify(emailService, never()).sendOtpEmailAsync(eq(personalEmail), anyString(), anyString(), anyString());

        // Confirm OTP record stored strictly against College Email
        List<OtpVerificationToken> otps = otpRepository.findAll();
        assertThat(otps).anyMatch(t -> collegeEmail.equalsIgnoreCase(t.getEmail()));
        assertThat(otps).noneMatch(t -> personalEmail.equalsIgnoreCase(t.getEmail()));

        // 7. Result publication -> notification sent ONLY to College Email
        clearInvocations(emailService);
        LocalDateTime now = LocalDateTime.now();
        Examination exam = new Examination();
        exam.setExamCode("CE-EMAIL-01");
        exam.setTitle("College Email Result Exam");
        exam.setDurationMinutes(30);
        exam.setTotalMarks(10);
        exam.setPassingMarks(4);
        exam.setStartTime(now.minusHours(2));
        exam.setEndTime(now.minusHours(1));
        exam.setStatus(ExamStatus.COMPLETED);
        exam = examinationRepository.saveAndFlush(exam);

        ExamAttempt att = new ExamAttempt();
        att.setExamination(exam);
        att.setStudent(student);
        att.setAttemptNumber(1);
        att.setStatus(AttemptStatus.SUBMITTED);
        att.setStartedAt(now.minusMinutes(50));
        att.setExpiresAt(now.minusMinutes(20));
        att.setSubmittedAt(now.minusMinutes(30));
        att = attemptRepository.saveAndFlush(att);

        ExamResult res = new ExamResult();
        res.setAttempt(att);
        res.setExamination(exam);
        res.setStudent(student);
        res.setTotalQuestions(10);
        res.setAnsweredQuestions(10);
        res.setCorrectAnswers(9);
        res.setObtainedMarks(9);
        res.setTotalMarks(10);
        res.setPercentage(BigDecimal.valueOf(90.0));
        res.setPassed(true);
        res.setPublicationStatus(PublicationStatus.PENDING);
        res.setEvaluationStatus("EVALUATED");
        res.setEvaluatedAt(now);
        res = resultRepository.saveAndFlush(res);

        resultService.setExamResultsPublication(exam.getId(), PublicationStatus.PUBLISHED);
        verify(emailService, timeout(5000).times(1))
                .sendResultReleaseEmail(eq(collegeEmail), eq("Rahul Verma"), eq("College Email Result Exam"));
        verify(emailService, never())
                .sendResultReleaseEmail(eq(personalEmail), anyString(), anyString());

        // 8. Master Sheet replacement revokes absent student login while preserving password hash & historical results
        MasterSheetBatch replacement = new MasterSheetBatch();
        replacement.setBatchName("Replacement Batch");
        replacement.setOriginalFilename("replacement.xlsx");
        replacement.setStatus(BatchStatus.STAGED);
        replacement.setTotalRows(1);
        replacement.setValidRows(1);
        replacement.setSavedRows(1);
        replacement = batchRepository.saveAndFlush(replacement);

        MasterSheetRecord otherRec = new MasterSheetRecord();
        otherRec.setBatch(replacement);
        otherRec.setRowNumber(2);
        otherRec.setStudentCode("421099");
        otherRec.setFullName("New Student");
        otherRec.setEmail("421099@student.nitandhra.ac.in");
        otherRec.setCollegeEmail("421099@student.nitandhra.ac.in");
        otherRec.setPersonalEmail("new.personal@gmail.com");
        otherRec.setDepartment("BTech");
        otherRec.setBranch("ECE");
        otherRec.setValidationStatus(MasterSheetValidationStatus.VALID);
        recordRepository.saveAndFlush(otherRec);

        masterSheetService.activateBatch(replacement.getId(), null);

        // Password hash preserved, historical attempt & published result preserved, login revoked!
        UserAccount afterReplace = userAccountRepository.findById(ua.getId()).orElseThrow();
        assertThat(afterReplace.getPasswordHash()).isEqualTo(initialHash);
        assertThat(afterReplace.getActive()).isFalse();
        assertThat(attemptRepository.findById(att.getId())).isPresent();
        assertThat(resultRepository.findById(res.getId())).isPresent();
        assertThat(resultRepository.findById(res.getId()).orElseThrow().getPublicationStatus())
                .isEqualTo(PublicationStatus.PUBLISHED);

        mockMvc.perform(post("/api/auth/student/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", collegeEmail,
                                "password", initialPass
                        ))))
                .andExpect(status().isForbidden());
    }
}
