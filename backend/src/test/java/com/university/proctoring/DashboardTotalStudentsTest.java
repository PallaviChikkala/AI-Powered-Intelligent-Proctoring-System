package com.university.proctoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.entity.enums.MasterSheetValidationStatus;
import com.university.proctoring.repository.MasterSheetBatchRepository;
import com.university.proctoring.repository.MasterSheetRecordRepository;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DashboardTotalStudentsTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private MasterSheetBatchRepository batchRepository;
    @Autowired private MasterSheetRecordRepository recordRepository;

    @Test
    void totalStudentsMatchesOnlyValidRecordsInActiveMasterSheet() throws Exception {
        UserAccount officer = userAccountRepository.findByEmailIgnoreCase("tap@nitandhra.ac.in").orElseThrow();
        String officerPwd = "TestOfficer@123";
        officer.setPasswordHash(passwordEncoder.encode(officerPwd));
        userAccountRepository.save(officer);
        String officerToken = "Bearer " + jwtService.generateAccessToken(officer.getId(), officer.getEmail(), officer.getRole());

        // 1. Seeded active batch has 5 valid students
        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalStudents").value(5));

        // 2. Add historical/inactive student and unlinked student account -> must NOT affect totalStudents
        Student historical = new Student();
        historical.setStudentCode("OLD2025001");
        historical.setFullName("Historical Student");
        historical.setEmail("historical.old@student.university.edu");
        historical.setActive(false);
        historical = studentRepository.save(historical);

        UserAccount oldAcc = new UserAccount();
        oldAcc.setEmail(historical.getEmail());
        oldAcc.setPasswordHash(passwordEncoder.encode("secret123"));
        oldAcc.setRole("STUDENT");
        oldAcc.setFullName(historical.getFullName());
        oldAcc.setStudentId(historical.getId());
        oldAcc.setEmailVerified(true);
        oldAcc.setActive(false);
        userAccountRepository.save(oldAcc);

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalStudents").value(5));

        // 3. Archive previous batch and activate a new batch with 2 VALID, 1 DUPLICATE, 1 INVALID row
        for (MasterSheetBatch prev : batchRepository.findByStatus(BatchStatus.ACTIVE)) {
            prev.setStatus(BatchStatus.ARCHIVED);
            batchRepository.save(prev);
        }

        MasterSheetBatch activeBatch = new MasterSheetBatch();
        activeBatch.setJobId("test-batch-job-1");
        activeBatch.setBatchName("Active Cohort");
        activeBatch.setOriginalFilename("active.xlsx");
        activeBatch.setStatus(BatchStatus.ACTIVE);
        activeBatch.setProcessingStage("COMPLETED");
        activeBatch.setTotalRows(4);
        activeBatch.setValidRows(2);
        activeBatch.setDuplicateRows(1);
        activeBatch.setInvalidRows(1);
        activeBatch.setSavedRows(2);
        activeBatch.setActivatedAt(LocalDateTime.now());
        activeBatch = batchRepository.save(activeBatch);

        Student valid1 = createStudent("NEW2026001", "Valid One", "valid1@student.university.edu", activeBatch.getId(), true);
        Student valid2 = createStudent("NEW2026002", "Valid Two", "valid2@student.university.edu", activeBatch.getId(), true);
        Student dupOrInactive = createStudent("NEW2026003", "Duplicate Row", "valid1.dup@student.university.edu", activeBatch.getId(), true);

        recordRepository.saveAll(List.of(
                createRecord(activeBatch, 2, valid1.getStudentCode(), valid1.getFullName(), valid1.getEmail(), MasterSheetValidationStatus.VALID, valid1.getId()),
                createRecord(activeBatch, 3, valid2.getStudentCode(), valid2.getFullName(), valid2.getEmail(), MasterSheetValidationStatus.VALID, valid2.getId()),
                createRecord(activeBatch, 4, dupOrInactive.getStudentCode(), dupOrInactive.getFullName(), dupOrInactive.getEmail(), MasterSheetValidationStatus.DUPLICATE, dupOrInactive.getId()),
                createRecord(activeBatch, 5, "BAD2026004", "Invalid Row", "not-an-email", MasterSheetValidationStatus.INVALID, null)
        ));

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalStudents").value(2));

        // 4. Edit roster (unlock + save keeping only valid1) -> totalStudents must drop to 1
        String unlockBody = mockMvc.perform(post("/api/master-sheets/unlock")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("password", officerPwd))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String msToken = objectMapper.readTree(unlockBody).path("data").path("accessToken").asText();

        Map<String, Object> savePayload = Map.of(
                "students", List.of(Map.of(
                        "id", valid1.getId(),
                        "serialNumber", "1",
                        "studentCode", valid1.getStudentCode(),
                        "fullName", valid1.getFullName(),
                        "email", valid1.getEmail()
                )),
                "removeStudentIds", List.of(valid2.getId())
        );
        mockMvc.perform(post("/api/master-sheets/save-roster")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", msToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(savePayload)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalStudents").value(1));

        // 5. Reset Master Sheet -> totalStudents must drop to 0
        mockMvc.perform(post("/api/master-sheets/reset")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", msToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("password", officerPwd, "confirmReset", true))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/dashboard").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalStudents").value(0));
    }

    private Student createStudent(String code, String name, String email, Long batchId, boolean active) {
        Student s = new Student();
        s.setStudentCode(code);
        s.setFullName(name);
        s.setEmail(email);
        s.setMasterSheetBatchId(batchId);
        s.setActive(active);
        return studentRepository.save(s);
    }

    private MasterSheetRecord createRecord(
            MasterSheetBatch batch, int rowNum, String code, String name, String email,
            MasterSheetValidationStatus status, Long linkedStudentId
    ) {
        MasterSheetRecord r = new MasterSheetRecord();
        r.setBatch(batch);
        r.setRowNumber(rowNum);
        r.setStudentCode(code);
        r.setFullName(name);
        r.setEmail(email);
        r.setValidationStatus(status);
        r.setLinkedStudentId(linkedStudentId);
        return r;
    }
}
