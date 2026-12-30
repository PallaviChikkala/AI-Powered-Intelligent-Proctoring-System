package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.ExamAttempt;
import com.university.proctoring.entity.ExamResult;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.AttemptStatus;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.MasterSheetValidationStatus;
import com.university.proctoring.entity.enums.PublicationStatus;
import com.university.proctoring.repository.ExamAttemptRepository;
import com.university.proctoring.repository.ExamResultRepository;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.MasterSheetBatchRepository;
import com.university.proctoring.repository.MasterSheetRecordRepository;
import com.university.proctoring.repository.StudentRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MasterSheetAnalyticsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private MasterSheetBatchRepository masterSheetBatchRepository;
    @Autowired private MasterSheetRecordRepository masterSheetRecordRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamAttemptRepository examAttemptRepository;
    @Autowired private ExamResultRepository examResultRepository;

    private String officerBearer() {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase("tap@nitandhra.ac.in").orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private Student saveStudent(String code, String name, String email, String dept, String branch, String batch, int year) {
        Student s = new Student();
        s.setStudentCode(code);
        s.setFullName(name);
        s.setEmail(email);
        s.setDepartment(dept);
        s.setBranch(branch);
        s.setGraduationBatch(batch);
        s.setYearOfStudy(year);
        s.setActive(true);
        return studentRepository.saveAndFlush(s);
    }

    private void addMasterRecord(MasterSheetBatch batch, int rowNum, String code, String name, String email,
                                 String dept, String branch, String gradBatch, int year) {
        MasterSheetRecord rec = new MasterSheetRecord();
        rec.setBatch(batch);
        rec.setRowNumber(rowNum);
        rec.setStudentCode(code);
        rec.setFullName(name);
        rec.setEmail(email);
        rec.setDepartment(dept);
        rec.setBranch(branch);
        rec.setGraduationBatch(gradBatch);
        rec.setYearOfStudy(year);
        rec.setValidationStatus(MasterSheetValidationStatus.VALID);
        masterSheetRecordRepository.saveAndFlush(rec);
    }

    private ExamResult saveEvaluatedResult(Examination exam, Student student, int obtained, int total, boolean passed, AttemptStatus attStatus) {
        LocalDateTime now = LocalDateTime.now();
        ExamAttempt att = new ExamAttempt();
        att.setExamination(exam);
        att.setStudent(student);
        att.setAttemptNumber(1);
        att.setStatus(attStatus);
        att.setStartedAt(now.minusMinutes(20));
        att.setExpiresAt(now.plusMinutes(10));
        att.setSubmittedAt(now.minusMinutes(5));
        att = examAttemptRepository.saveAndFlush(att);

        ExamResult res = new ExamResult();
        res.setAttempt(att);
        res.setExamination(exam);
        res.setStudent(student);
        res.setTotalQuestions(total);
        res.setAnsweredQuestions(total);
        res.setCorrectAnswers(obtained);
        res.setObtainedMarks(obtained);
        res.setTotalMarks(total);
        res.setPercentage(BigDecimal.valueOf(total > 0 ? (obtained * 100.0) / total : 0.0));
        res.setPassed(passed);
        res.setPublicationStatus(PublicationStatus.PUBLISHED);
        res.setEvaluationStatus("EVALUATED");
        res.setPublishedAt(now);
        res.setEvaluatedAt(now);
        return examResultRepository.saveAndFlush(res);
    }

    @Test
    void analyticsUsesActiveMasterSheetDepartmentsSupportsAllFiltersAndDualExports() throws Exception {
        String token = officerBearer();

        // Deactivate any seeded active batch so our test batch is the single authoritative active Master Sheet
        for (MasterSheetBatch existing : masterSheetBatchRepository.findByStatus(BatchStatus.ACTIVE)) {
            existing.setStatus(BatchStatus.ARCHIVED);
            masterSheetBatchRepository.saveAndFlush(existing);
        }

        // Clear prior exam results so score analytics assertions match exact seeded counts
        // (leaving seeded exam_attempts intact to respect violation foreign keys)
        examResultRepository.deleteAll();

        MasterSheetBatch activeBatch = new MasterSheetBatch();
        activeBatch.setBatchName("Multi-Dept Test Sheet");
        activeBatch.setOriginalFilename("multi_dept_master.xlsx");
        activeBatch.setStatus(BatchStatus.ACTIVE);
        activeBatch.setActivatedAt(LocalDateTime.now());
        activeBatch.setTotalRows(3);
        activeBatch.setValidRows(3);
        activeBatch.setSavedRows(3);
        activeBatch = masterSheetBatchRepository.saveAndFlush(activeBatch);

        Student cseStudent = saveStudent("MS26CSE01", "CSE Candidate", "ms26cse01@nitandhra.ac.in", "Btech", "CSE", "2026", 4);
        Student eeeStudent = saveStudent("MS26EEE01", "EEE Candidate", "ms26eee01@nitandhra.ac.in", "BTech", "EEE", "2027", 3);
        // Student absent from active Master Sheet, with a stale student.department value "CSE"
        Student unmappedStudent = saveStudent("MS99OLD01", "Former Candidate", "ms99old01@nitandhra.ac.in", "Btech", "CSE", "2025", 4);

        // Active Master Sheet has 3 distinct departments: CSE, EEE, and ECE (ECE has 0 results)
        addMasterRecord(activeBatch, 1, "ms26cse01 ", "CSE Candidate", "ms26cse01@nitandhra.ac.in", "Btech", " cse ", "2026", 4);
        addMasterRecord(activeBatch, 2, "MS26EEE01", "EEE Candidate", "ms26eee01@nitandhra.ac.in", "BTech", "EEE", "2027", 3);
        addMasterRecord(activeBatch, 3, "MS26ECE01", "ECE Candidate", "ms26ece01@nitandhra.ac.in", "B.Tech", "ece", "2027", 3);

        LocalDateTime now = LocalDateTime.now();
        Examination exam1 = new Examination();
        exam1.setExamCode("MS-EXAM-10");
        exam1.setTitle("Placement Test 10");
        exam1.setDurationMinutes(30);
        exam1.setTotalMarks(10);
        exam1.setPassingMarks(4);
        exam1.setStartTime(now.minusHours(2));
        exam1.setEndTime(now.minusHours(1));
        exam1.setStatus(ExamStatus.COMPLETED);
        exam1 = examinationRepository.saveAndFlush(exam1);

        Examination exam2 = new Examination();
        exam2.setExamCode("MS-EXAM-20");
        exam2.setTitle("Placement Test 20");
        exam2.setDurationMinutes(45);
        exam2.setTotalMarks(20);
        exam2.setPassingMarks(8);
        exam2.setStartTime(now.minusMinutes(90));
        exam2.setEndTime(now.minusMinutes(45));
        exam2.setStatus(ExamStatus.COMPLETED);
        exam2 = examinationRepository.saveAndFlush(exam2);

        // exam1: CSE = 9/10 (90%), EEE = 7/10 (70%), unmapped = 5/10 (50%, AUTO_SUBMITTED)
        saveEvaluatedResult(exam1, cseStudent, 9, 10, true, AttemptStatus.SUBMITTED);
        saveEvaluatedResult(exam1, eeeStudent, 7, 10, true, AttemptStatus.SUBMITTED);
        saveEvaluatedResult(exam1, unmappedStudent, 5, 10, true, AttemptStatus.AUTO_SUBMITTED);

        // exam2: EEE = 18/20 (90%)
        saveEvaluatedResult(exam2, eeeStudent, 18, 20, true, AttemptStatus.SUBMITTED);

        // 1. Default view (All Departments, All Examinations)
        MvcResult allRes = mockMvc.perform(get("/api/results/analytics").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluatedCount").value(4))
                .andExpect(jsonPath("$.data.normalizedAcrossExams").value(true))
                .andExpect(jsonPath("$.data.overallBucket.range90To100").value(2))
                .andExpect(jsonPath("$.data.overallBucket.range70To79").value(1))
                .andExpect(jsonPath("$.data.overallBucket.below60").value(1))
                .andExpect(jsonPath("$.data.averagePercentage").value(75.0))
                .andReturn();
        JsonNode allData = objectMapper.readTree(allRes.getResponse().getContentAsString()).path("data");

        List<String> availableDepts = new ArrayList<>();
        allData.path("availableDepartments").forEach(n -> availableDepts.add(n.asText()));
        assertThat(availableDepts).containsExactly("CSE", "ECE", "EEE");

        List<String> summaryDepts = new ArrayList<>();
        allData.path("departmentSummaries").forEach(n -> summaryDepts.add(n.path("department").asText()));
        assertThat(summaryDepts).containsExactly("CSE", "EEE", "Not in Active Master Sheet");

        // 2. Filter by CSE -> must NOT pull in unmappedStudent whose stale student.branch is "CSE"
        mockMvc.perform(get("/api/results/analytics")
                        .header("Authorization", token)
                        .param("department", "CSE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluatedCount").value(1))
                .andExpect(jsonPath("$.data.averagePercentage").value(90.0))
                .andExpect(jsonPath("$.data.filteredResults[0].studentCode").value("MS26CSE01"));

        // 3. Filter by EEE -> average of 70% and 90% = 80%
        mockMvc.perform(get("/api/results/analytics")
                        .header("Authorization", token)
                        .param("department", "EEE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluatedCount").value(2))
                .andExpect(jsonPath("$.data.averagePercentage").value(80.0));

        // 4. Filter by ECE (present in Master Sheet with 0 results) -> graceful empty state
        mockMvc.perform(get("/api/results/analytics")
                        .header("Authorization", token)
                        .param("department", "ECE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluatedCount").value(0));

        // 5. Combined filter: examinationId + batch + scoreRange
        mockMvc.perform(get("/api/results/analytics")
                        .header("Authorization", token)
                        .param("examinationId", String.valueOf(exam1.getId()))
                        .param("batch", "2027")
                        .param("scoreRange", "70-79.99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluatedCount").value(1))
                .andExpect(jsonPath("$.data.filteredResults[0].studentCode").value("MS26EEE01"));

        // 6. Newly created exam appears in GET /api/examinations; deleted exam disappears
        MvcResult createRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examCode", "MS-TEMP-99",
                                "title", "Temporary Exam Check",
                                "durationMinutes", 15,
                                "totalMarks", 10,
                                "passingMarks", 4,
                                "startTime", now.plusDays(1).toString(),
                                "endTime", now.plusDays(1).plusMinutes(15).toString(),
                                "status", "DRAFT"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long tempExamId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        MvcResult listAfterCreate = mockMvc.perform(get("/api/examinations").header("Authorization", token))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(listAfterCreate.getResponse().getContentAsString()).contains("MS-TEMP-99");

        mockMvc.perform(delete("/api/examinations/" + tempExamId).header("Authorization", token))
                .andExpect(status().isOk());

        MvcResult listAfterDelete = mockMvc.perform(get("/api/examinations").header("Authorization", token))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(listAfterDelete.getResponse().getContentAsString()).doesNotContain("MS-TEMP-99");

        // 7. Filtered Excel export contains only 1 row (EEE, exam2) after the 5-row banner+header
        byte[] filteredXlsx = mockMvc.perform(get("/api/results/export/excel")
                        .header("Authorization", token)
                        .param("examinationId", String.valueOf(exam2.getId()))
                        .param("department", "EEE"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(filteredXlsx))) {
            assertThat(wb.getSheetName(3)).isEqualTo("Examination Summary");
            Sheet studentSheet = wb.getSheetAt(0);
            assertThat(studentSheet.getLastRowNum()).isEqualTo(5); // 4 banner rows + header + 1 data row
            assertThat(studentSheet.getRow(5).getCell(1).getStringCellValue()).isEqualTo("MS26EEE01");
        }

        // 8. All Examinations Excel export contains ALL 4 rows and both exams in Examination Summary
        byte[] allXlsx = mockMvc.perform(get("/api/results/export/excel")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(allXlsx))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(4);
            Sheet studentSheet = wb.getSheetAt(0);
            assertThat(studentSheet.getLastRowNum()).isEqualTo(8); // 4 banner rows + header + 4 data rows
            Sheet examSummary = wb.getSheet("Examination Summary");
            assertThat(examSummary).isNotNull();
            assertThat(examSummary.getLastRowNum()).isEqualTo(2); // header + 2 exams
            assertThat(examSummary.getRow(1).getCell(0).getStringCellValue()).isEqualTo("MS-EXAM-10");
            assertThat(examSummary.getRow(2).getCell(0).getStringCellValue()).isEqualTo("MS-EXAM-20");
        }

        // 9. Filtered and All Exams PDF exports both return valid non-empty PDFs
        byte[] filteredPdf = mockMvc.perform(get("/api/results/export/pdf")
                        .header("Authorization", token)
                        .param("department", "CSE"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(filteredPdf.length).isGreaterThan(1000);
        assertThat(new String(filteredPdf, 0, 5)).isEqualTo("%PDF-");

        byte[] allPdf = mockMvc.perform(get("/api/results/export/pdf")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(allPdf.length).isGreaterThan(1000);
        assertThat(new String(allPdf, 0, 5)).isEqualTo("%PDF-");
    }
}
