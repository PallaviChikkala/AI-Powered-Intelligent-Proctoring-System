package com.university.proctoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.Violation;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.entity.enums.ViolationSeverity;
import com.university.proctoring.entity.enums.ViolationSource;
import com.university.proctoring.entity.enums.ViolationType;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.JwtService;
import com.university.proctoring.util.StorageService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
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
@TestPropertySource(properties = {
        "app.storage.local-dir=build/tmp/test-uploads",
        "app.storage.scan-fallback-dirs=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ExaminationDeletionAndEvidenceTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ViolationRepository violationRepository;
    @Autowired private MasterSheetBatchRepository masterSheetBatchRepository;
    @Autowired private StorageService storageService;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private Long createExam(String officerToken, String code, LocalDateTime start, LocalDateTime end, Long qId) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", code),
                                Map.entry("title", "Test Exam " + code),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", start.toString()),
                                Map.entry("endTime", end.toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(qId)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data").path("id").asLong();
    }

    @Test
    void individualAndBulkExamDeletionRespectsActiveExamsAndPreservesCoreData() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        Long qId = questionRepository.findAll().get(0).getId();
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        long initialStudents = studentRepository.count();
        long initialBatches = masterSheetBatchRepository.count();

        LocalDateTime now = LocalDateTime.now();
        Long draftId = createExam(officerToken, "DEL-DRAFT-01", now.plusHours(1), now.plusHours(2), qId);
        Long schedId = createExam(officerToken, "DEL-SCHED-01", now.plusHours(2), now.plusHours(3), qId);
        Long keepDraftId = createExam(officerToken, "DEL-KEEP-01", now.plusHours(3), now.plusHours(4), qId);
        Long activeId = createExam(officerToken, "DEL-ACTIVE-01", now.minusMinutes(5), now.plusHours(1), qId);

        mockMvc.perform(post("/api/examinations/" + schedId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/examinations/" + activeId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk());
        assertThat(examinationRepository.findById(schedId).orElseThrow().getStatus()).isEqualTo(ExamStatus.SCHEDULED);
        assertThat(examinationRepository.findById(activeId).orElseThrow().getStatus()).isEqualTo(ExamStatus.ACTIVE);

        // Start attempt & record EXCESSIVE_NOISE_DETECTED idempotently on active exam
        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", activeId,
                                "studentId", diya.getId(),
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        Long attemptId = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data").path("attemptId").asLong();

        mockMvc.perform(post("/api/violations")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "attemptId", attemptId,
                                "examinationId", activeId,
                                "studentId", diya.getId(),
                                "violationType", "EXCESSIVE_NOISE_DETECTED",
                                "severity", "MEDIUM",
                                "source", "BROWSER_TELEMETRY",
                                "description", "Sustained loud noise",
                                "eventId", "noise-evt-1"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.totalWarningCount").value(1));

        mockMvc.perform(post("/api/violations")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "attemptId", attemptId,
                                "examinationId", activeId,
                                "studentId", diya.getId(),
                                "violationType", "EXCESSIVE_NOISE_DETECTED",
                                "severity", "MEDIUM",
                                "source", "BROWSER_TELEMETRY",
                                "description", "Sustained loud noise dup",
                                "eventId", "noise-evt-1"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.totalWarningCount").value(1));

        // 1. Delete single DRAFT
        mockMvc.perform(delete("/api/examinations/" + draftId).header("Authorization", officerToken))
                .andExpect(status().isOk());
        assertThat(examinationRepository.findById(draftId)).isEmpty();
        assertThat(examinationRepository.findById(schedId)).isPresent();
        assertThat(examinationRepository.findById(keepDraftId)).isPresent();

        // 2. Delete single SCHEDULED
        mockMvc.perform(delete("/api/examinations/" + schedId).header("Authorization", officerToken))
                .andExpect(status().isOk());
        assertThat(examinationRepository.findById(schedId)).isEmpty();
        assertThat(examinationRepository.findById(keepDraftId)).isPresent();

        // 3. Cannot delete ACTIVE examination
        mockMvc.perform(delete("/api/examinations/" + activeId).header("Authorization", officerToken))
                .andExpect(status().isConflict());
        assertThat(examinationRepository.findById(activeId)).isPresent();

        // 4. Bulk delete without confirm token fails
        mockMvc.perform(delete("/api/examinations").header("Authorization", officerToken))
                .andExpect(status().isBadRequest());

        // 5. Bulk delete with officer password via POST /api/examinations/delete-all removes non-active exams and skips ACTIVE
        MvcResult bulkRes = mockMvc.perform(post("/api/examinations/delete-all")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("password", "Officer@123"))))
                .andExpect(status().isOk())
                .andReturn();
        var bulkData = objectMapper.readTree(bulkRes.getResponse().getContentAsString()).path("data");
        assertThat(bulkData.path("deletedCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(bulkData.path("skippedActiveCount").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(examinationRepository.findById(keepDraftId)).isEmpty();
        assertThat(examinationRepository.findById(activeId)).isPresent();

        // 6. COPY_PASTE_ATTEMPT is informational only -> never persisted as a violation or increments warning count
        long countBeforeCopy = violationRepository.countByAttemptId(attemptId);
        mockMvc.perform(post("/api/violations")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "attemptId", attemptId,
                                "examinationId", activeId,
                                "studentId", diya.getId(),
                                "violationType", "COPY_PASTE_ATTEMPT",
                                "severity", "LOW",
                                "source", "BROWSER_TELEMETRY",
                                "description", "Attempted copy action",
                                "eventId", "copy-evt-ignored-1"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.totalWarningCount").value((int) countBeforeCopy));
        assertThat(violationRepository.countByAttemptId(attemptId)).isEqualTo(countBeforeCopy);

        // Core records untouched
        assertThat(studentRepository.count()).isEqualTo(initialStudents);
        assertThat(masterSheetBatchRepository.count()).isEqualTo(initialBatches);
    }

    @Test
    void clearAllEvidenceDeletesStoredFilesRespectsFiltersAndKeepsViolationRows() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        Long qId = questionRepository.findAll().get(0).getId();
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        LocalDateTime now = LocalDateTime.now();

        Long examAId = createExam(officerToken, "EVID-A-01", now.plusHours(1), now.plusHours(2), qId);
        Long examBId = createExam(officerToken, "EVID-B-01", now.plusHours(1), now.plusHours(2), qId);
        Examination examA = examinationRepository.findById(examAId).orElseThrow();
        Examination examB = examinationRepository.findById(examBId).orElseThrow();

        byte[] dummyJpg = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10};
        StorageService.StoredFile fileA1 = storageService.storeImageBytes(dummyJpg, "evidence", "test_a1.jpg");
        StorageService.StoredFile fileA2 = storageService.storeImageBytes(dummyJpg, "evidence", "test_a2.jpg");
        StorageService.StoredFile fileB1 = storageService.storeImageBytes(dummyJpg, "evidence", "test_b1.jpg");

        Path pathA1 = storageService.resolveLocalPath(fileA1.url());
        Path pathA2 = storageService.resolveLocalPath(fileA2.url());
        Path pathB1 = storageService.resolveLocalPath(fileB1.url());
        assertThat(Files.exists(pathA1)).isTrue();
        assertThat(Files.exists(pathA2)).isTrue();
        assertThat(Files.exists(pathB1)).isTrue();

        Violation vA1 = createViolationWithShot(examA, diya, fileA1.url());
        Violation vA2 = createViolationWithShot(examA, diya, fileA2.url());
        Violation vB1 = createViolationWithShot(examB, diya, fileB1.url());

        // Individual delete on vA1
        mockMvc.perform(delete("/api/violations/" + vA1.getId() + "/evidence").header("Authorization", officerToken))
                .andExpect(status().isOk());
        assertThat(Files.exists(pathA1)).isFalse();
        assertThat(violationRepository.findById(vA1.getId()).orElseThrow().getScreenshotUrl()).isNull();

        // Filtered clear-all on examA only -> clears vA2, leaves examB's vB1 intact!
        mockMvc.perform(delete("/api/violations/evidence")
                        .header("Authorization", officerToken)
                        .param("examinationId", String.valueOf(examAId))
                        .param("confirm", "CLEAR_ALL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clearedCount").value(1))
                .andExpect(jsonPath("$.data.deletedFilesCount").value(1));

        assertThat(Files.exists(pathA2)).isFalse();
        assertThat(violationRepository.findById(vA2.getId())).isPresent();
        assertThat(violationRepository.findById(vA2.getId()).orElseThrow().getScreenshotUrl()).isNull();

        // Exam B image MUST remain untouched
        assertThat(Files.exists(pathB1)).isTrue();
        assertThat(violationRepository.findById(vB1.getId()).orElseThrow().getScreenshotUrl()).isEqualTo(fileB1.url());

        // Plant an unreferenced orphan file inside test-uploads/evidence and a question image that MUST survive
        Path orphanEvidence = Path.of("build", "tmp", "test-uploads", "evidence", "orphan_test_dup_att999.jpg").toAbsolutePath().normalize();
        Path questionImage = Path.of("build", "tmp", "test-uploads", "question-images", "keep_question_test.jpg").toAbsolutePath().normalize();
        Files.createDirectories(orphanEvidence.getParent());
        Files.createDirectories(questionImage.getParent());
        Files.write(orphanEvidence, dummyJpg);
        Files.write(questionImage, dummyJpg);
        try {
            // Accurate count endpoint reports referenced (1) + orphaned (1) = 2 available images before clearing
            mockMvc.perform(get("/api/violations/evidence/count")
                            .header("Authorization", officerToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.referencedCount").value(1))
                    .andExpect(jsonPath("$.data.existingReferencedFilesCount").value(1))
                    .andExpect(jsonPath("$.data.orphanedFilesCount").value(1))
                    .andExpect(jsonPath("$.data.totalAvailableImages").value(2));

            // Unfiltered clear-all clears vB1 AND removes orphan file, reports accurate counts, keeps question image!
            mockMvc.perform(delete("/api/violations/evidence")
                            .header("Authorization", officerToken)
                            .param("confirm", "CLEAR_ALL"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.clearedCount").value(1))
                    .andExpect(jsonPath("$.data.deletedFilesCount").value(1))
                    .andExpect(jsonPath("$.data.orphanedFilesDeletedCount").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                    .andExpect(jsonPath("$.data.failedFilesCount").value(0))
                    .andExpect(jsonPath("$.data.remainingReferencedCount").value(0));

            // Count endpoint now accurately reports 0
            mockMvc.perform(get("/api/violations/evidence/count")
                            .header("Authorization", officerToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalAvailableImages").value(0))
                    .andExpect(jsonPath("$.data.referencedCount").value(0))
                    .andExpect(jsonPath("$.data.orphanedFilesCount").value(0));

            assertThat(Files.exists(pathB1)).isFalse();
            assertThat(Files.exists(orphanEvidence)).isFalse();
            assertThat(violationRepository.findById(vB1.getId())).isPresent();
            assertThat(violationRepository.findById(vB1.getId()).orElseThrow().getScreenshotUrl()).isNull();
            assertThat(Files.exists(questionImage)).isTrue();
        } finally {
            Files.deleteIfExists(orphanEvidence);
            Files.deleteIfExists(questionImage);
        }
    }

    @Test
    void clearAllEvidenceDeletesFivePhysicalFilesAndRemovesAllActiveAndMetadataOnlyRows() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        Long qId = questionRepository.findAll().get(0).getId();
        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        LocalDateTime now = LocalDateTime.now();
        Long examId = createExam(officerToken, "EVID-5REAL-01", now.plusHours(1), now.plusHours(2), qId);
        Examination exam = examinationRepository.findById(examId).orElseThrow();

        // 1. Create 5 real physical JPEG files + 5 DB references
        byte[] dummyJpg = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10};
        java.util.List<Path> physicalPaths = new java.util.ArrayList<>();
        java.util.List<Long> violationIds = new java.util.ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            StorageService.StoredFile sf = storageService.storeImageBytes(dummyJpg, "evidence", "real_five_" + i + ".jpg");
            Path p = storageService.resolveLocalPath(sf.url());
            assertThat(Files.exists(p)).isTrue();
            physicalPaths.add(p);
            violationIds.add(createViolationWithShot(exam, diya, sf.url()).getId());
        }

        // 2. Also add 1 stale missing-file reference and 1 metadata-only ("No image") row
        Violation staleMissing = createViolationWithShot(exam, diya, "/uploads/evidence/nonexistent_stale_999.jpg");
        violationIds.add(staleMissing.getId());
        Violation metaOnly = new Violation();
        metaOnly.setExamination(exam);
        metaOnly.setStudent(diya);
        metaOnly.setViolationType(ViolationType.TAB_SWITCH_DETECTED);
        metaOnly.setSeverity(ViolationSeverity.MEDIUM);
        metaOnly.setSource(ViolationSource.BROWSER_TELEMETRY);
        metaOnly.setDescription("Tab switch without image");
        metaOnly.setScreenshotUrl(null);
        metaOnly.setOccurredAt(LocalDateTime.now());
        metaOnly = violationRepository.save(metaOnly);
        violationIds.add(metaOnly.getId());

        // 3. Verify count endpoint reports exact matching counts for this exam
        mockMvc.perform(get("/api/violations/evidence/count")
                        .header("Authorization", officerToken)
                        .param("examinationId", String.valueOf(examId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.existingReferencedFilesCount").value(5))
                .andExpect(jsonPath("$.data.missingReferencedCount").value(1))
                .andExpect(jsonPath("$.data.referencedCount").value(6))
                .andExpect(jsonPath("$.data.activeQueueCount").value(7))
                .andExpect(jsonPath("$.data.clearableCount").value(7));

        // 4. Execute Clear Evidence Images
        mockMvc.perform(delete("/api/violations/evidence")
                        .header("Authorization", officerToken)
                        .param("examinationId", String.valueOf(examId))
                        .param("confirm", "CLEAR_ALL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedFilesCount").value(5))
                .andExpect(jsonPath("$.data.missingFilesCount").value(1))
                .andExpect(jsonPath("$.data.clearedCount").value(6))
                .andExpect(jsonPath("$.data.archivedRowsCount").value(7))
                .andExpect(jsonPath("$.data.failedFilesCount").value(0))
                .andExpect(jsonPath("$.data.remainingReferencedCount").value(0));

        // 5. All 5 physical files MUST be gone from disk
        for (Path p : physicalPaths) {
            assertThat(Files.exists(p)).isFalse();
        }

        // 6. Active dashboard query MUST return 0 rows (empty)
        mockMvc.perform(get("/api/violations")
                        .header("Authorization", officerToken)
                        .param("examinationId", String.valueOf(examId))
                        .param("archived", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // 7. Count endpoint MUST now report 0 everywhere
        mockMvc.perform(get("/api/violations/evidence/count")
                        .header("Authorization", officerToken)
                        .param("examinationId", String.valueOf(examId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAvailableImages").value(0))
                .andExpect(jsonPath("$.data.referencedCount").value(0))
                .andExpect(jsonPath("$.data.activeQueueCount").value(0))
                .andExpect(jsonPath("$.data.clearableCount").value(0));

        // 8. All 7 audit rows remain preserved in DB with screenshotUrl=null and archivedFromQueue=true
        for (Long vid : violationIds) {
            Violation reloaded = violationRepository.findById(vid).orElseThrow();
            assertThat(reloaded.getScreenshotUrl()).isNull();
            assertThat(reloaded.getArchivedFromQueue()).isTrue();
        }
    }

    private Violation createViolationWithShot(Examination exam, Student student, String shotUrl) {
        Violation v = new Violation();
        v.setExamination(exam);
        v.setStudent(student);
        v.setViolationType(ViolationType.PHONE_DETECTED);
        v.setSeverity(ViolationSeverity.HIGH);
        v.setSource(ViolationSource.AI_ENGINE);
        v.setDescription("Test evidence violation");
        v.setScreenshotUrl(shotUrl);
        v.setOccurredAt(LocalDateTime.now());
        return violationRepository.save(v);
    }
}
