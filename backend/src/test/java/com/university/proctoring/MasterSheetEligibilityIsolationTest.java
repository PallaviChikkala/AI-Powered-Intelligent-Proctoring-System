package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.MasterSheetBatch;
import com.university.proctoring.entity.MasterSheetRecord;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.BatchStatus;
import com.university.proctoring.entity.enums.MasterSheetValidationStatus;
import com.university.proctoring.repository.MasterSheetBatchRepository;
import com.university.proctoring.repository.MasterSheetRecordRepository;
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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MasterSheetEligibilityIsolationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private MasterSheetBatchRepository batchRepository;
    @Autowired private MasterSheetRecordRepository recordRepository;
    @Autowired private QuestionRepository questionRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private void archiveAllActiveBatchesAndDeactivateStudents() {
        for (MasterSheetBatch prev : batchRepository.findByStatus(BatchStatus.ACTIVE)) {
            prev.setStatus(BatchStatus.ARCHIVED);
            batchRepository.save(prev);
        }
        for (Student s : studentRepository.findAll()) {
            if (Boolean.TRUE.equals(s.getActive())) {
                s.setActive(false);
                studentRepository.save(s);
            }
        }
    }

    private MasterSheetBatch activateBatchWithStudents(String batchName, List<StudentSeed> seeds) {
        archiveAllActiveBatchesAndDeactivateStudents();

        MasterSheetBatch batch = new MasterSheetBatch();
        batch.setBatchName(batchName);
        batch.setOriginalFilename(batchName + ".xlsx");
        batch.setStatus(BatchStatus.ACTIVE);
        batch.setTotalRows(seeds.size());
        batch.setValidRows(seeds.size());
        batch.setSavedRows(seeds.size());
        batch.setActivatedAt(LocalDateTime.now());
        batch = batchRepository.save(batch);

        int row = 2;
        for (StudentSeed seed : seeds) {
            Student s = new Student();
            s.setStudentCode(seed.code());
            s.setFullName(seed.name());
            s.setEmail(seed.email());
            s.setDepartment(seed.dept());
            s.setBranch(seed.branch());
            s.setYearOfStudy(4);
            s.setCgpa(new BigDecimal(seed.cgpa()));
            s.setGender(seed.gender());
            s.setPwd(seed.pwd());
            s.setActiveBacklogs(seed.backlogs());
            s.setMasterSheetBatchId(batch.getId());
            s.setActive(true);
            s = studentRepository.save(s);

            MasterSheetRecord rec = new MasterSheetRecord();
            rec.setBatch(batch);
            rec.setRowNumber(row++);
            rec.setStudentCode(s.getStudentCode());
            rec.setFullName(s.getFullName());
            rec.setEmail(s.getEmail());
            rec.setDepartment(s.getDepartment());
            rec.setBranch(s.getBranch());
            rec.setCgpa(s.getCgpa());
            rec.setGender(s.getGender());
            rec.setPwd(s.getPwd());
            rec.setValidationStatus(MasterSheetValidationStatus.VALID);
            rec.setLinkedStudentId(s.getId());
            recordRepository.save(rec);

            UserAccount acc = new UserAccount();
            acc.setEmail(s.getEmail());
            acc.setPasswordHash(passwordEncoder.encode("Pass@123"));
            acc.setRole("STUDENT");
            acc.setFullName(s.getFullName());
            acc.setDepartment(s.getDepartment());
            acc.setStudentId(s.getId());
            acc.setEmailVerified(true);
            acc.setActive(true);
            userAccountRepository.save(acc);
        }
        return batch;
    }

    private record StudentSeed(String code, String name, String email, String dept, String branch, String cgpa, String gender, boolean pwd, int backlogs) {}

    @Test
    void eligibilityFiltersUseOnlyLatestActiveMasterSheetAndExcludePreviousAndSeedRecords() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        Long anyQuestionId = questionRepository.findAll().get(0).getId();

        // 1. Activate Master Sheet A (ECE/ME students)
        MasterSheetBatch batchA = activateBatchWithStudents("Master Sheet A", List.of(
                new StudentSeed("MSA001", "Alice A", "alice.a@nitandhra.ac.in", "BTech", "ECE", "8.90", "Female", false, 0),
                new StudentSeed("MSA002", "Bob A", "bob.a@nitandhra.ac.in", "BTech", "MECH", "7.50", "Male", false, 1)
        ));

        // 2. Verify eligibility options & filter return ONLY A's students (no seeded UNI2026CS001/002)
        mockMvc.perform(get("/api/students/eligibility-options").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeBatchId").value(batchA.getId()))
                .andExpect(jsonPath("$.data.totalActiveStudents").value(2))
                .andExpect(jsonPath("$.data.branches.length()").value(2));

        mockMvc.perform(get("/api/students/filter").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[?(@.studentCode=='MSA001')]").exists())
                .andExpect(jsonPath("$.data[?(@.studentCode=='MSA002')]").exists())
                .andExpect(jsonPath("$.data[?(@.studentCode=='UNI2026CS001')]").doesNotExist())
                .andExpect(jsonPath("$.data[?(@.studentCode=='UNI2026CS002')]").doesNotExist());

        // Create a DRAFT exam with minCgpa 8.50 (matches MSA001 in Batch A; no manual student IDs sent)
        LocalDateTime now = LocalDateTime.now();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "ELIG-TEST-01"),
                                Map.entry("title", "Automatic Eligibility Test"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 4),
                                Map.entry("startTime", now.minusMinutes(10).toString()),
                                Map.entry("endTime", now.plusHours(2).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("questionIds", List.of(anyQuestionId)),
                                Map.entry("eligibilityFilterJson", "{\"minCgpa\":\"8.50\"}")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.eligibleStudentCount").value(1))
                .andReturn();
        Long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        // 3. Replace with Master Sheet B (CSE/IT students)
        MasterSheetBatch batchB = activateBatchWithStudents("Master Sheet B", List.of(
                new StudentSeed("MSB001", "Clara B", "clara.b@nitandhra.ac.in", "BTech", "CSE", "9.20", "Female", false, 0),
                new StudentSeed("MSB002", "David B", "david.b@nitandhra.ac.in", "BTech", "IT", "8.60", "Male", true, 0),
                new StudentSeed("MSB003", "Eve B", "eve.b@nitandhra.ac.in", "BTech", "CSE", "7.10", "Female", false, 2)
        ));

        // 4. Verify options & branches reflect ONLY Master Sheet B (no ECE/MECH from A, no seeded branches)
        mockMvc.perform(get("/api/students/eligibility-options").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeBatchId").value(batchB.getId()))
                .andExpect(jsonPath("$.data.totalActiveStudents").value(3))
                .andExpect(jsonPath("$.data.branches[?(@=='CSE')]").exists())
                .andExpect(jsonPath("$.data.branches[?(@=='IT')]").exists())
                .andExpect(jsonPath("$.data.branches[?(@=='ECE')]").doesNotExist())
                .andExpect(jsonPath("$.data.branches[?(@=='MECH')]").doesNotExist());

        mockMvc.perform(get("/api/students/filter").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[?(@.studentCode=='MSA001')]").doesNotExist())
                .andExpect(jsonPath("$.data[?(@.studentCode=='UNI2026CS001')]").doesNotExist());

        // 5. Verify combined filters work automatically (minCgpa=8.5, branch=CSE, pwd=false -> only MSB001)
        mockMvc.perform(get("/api/students/filter")
                        .param("minCgpa", "8.5")
                        .param("branch", "CSE")
                        .param("pwd", "false")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].studentCode").value("MSB001"));

        // 6. Publish the DRAFT exam -> must automatically re-resolve against Master Sheet B (minCgpa 8.50 -> MSB001 & MSB002 ONLY!)
        MvcResult pubRes = mockMvc.perform(post("/api/examinations/" + examId + "/publish?activateNow=true")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.eligibleStudentCount").value(2))
                .andReturn();

        JsonNode pubData = objectMapper.readTree(pubRes.getResponse().getContentAsString()).path("data");
        List<Long> assignedIds = new java.util.ArrayList<>();
        pubData.path("eligibleStudentIds").forEach(n -> assignedIds.add(n.asLong()));

        Long msb1Id = studentRepository.findByStudentCode("MSB001").orElseThrow().getId();
        Long msb2Id = studentRepository.findByStudentCode("MSB002").orElseThrow().getId();
        Long msa1Id = studentRepository.findByStudentCode("MSA001").orElseThrow().getId();
        Long seedId = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow().getId();

        assertThat(assignedIds).containsExactlyInAnyOrder(msb1Id, msb2Id);
        assertThat(assignedIds).doesNotContain(msa1Id, seedId);
    }
}
