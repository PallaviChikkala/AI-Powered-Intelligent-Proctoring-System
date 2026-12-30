package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.JwtService;
import com.university.proctoring.service.MasterSheetService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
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
class ExamSchemaAndPhotoAndAttributionIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private StudyMaterialRepository studyMaterialRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private MasterSheetService masterSheetService;
    @Autowired private StudentPhotoRepository studentPhotoRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private byte[] makeValidImageBytes(String format, Color color) throws Exception {
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 32, 32);
        g.dispose();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(img, format, bos);
        return bos.toByteArray();
    }

    @Test
    void examCreationPersistsRequireSafeExamBrowserFalseAndPreservesSettings() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        Question anyQ = questionRepository.findAll().get(0);

        MvcResult createRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "NO-SEB-DEFAULT-01"),
                                Map.entry("title", "Browser Native Proctored Exam"),
                                Map.entry("durationMinutes", 45),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 4),
                                Map.entry("startTime", LocalDateTime.now().plusHours(2).withNano(0).toString()),
                                Map.entry("endTime", LocalDateTime.now().plusHours(4).withNano(0).toString()),
                                Map.entry("requireIdVerification", true),
                                Map.entry("requireCamera", true),
                                Map.entry("requireMicrophone", true),
                                Map.entry("requireScreenShare", false),
                                Map.entry("tabSwitchPolicy", "WARN"),
                                Map.entry("maxTabSwitches", 3),
                                Map.entry("questionIds", List.of(anyQ.getId()))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();

        Long examId = objectMapper.readTree(createRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        // Confirm directly at DB level and entity level that require_safe_exam_browser is FALSE
        Boolean dbFlag = jdbcTemplate.queryForObject(
                "SELECT require_safe_exam_browser FROM examinations WHERE id = ?", Boolean.class, examId);
        assertThat(dbFlag).isFalse();

        Examination persisted = examinationRepository.findById(examId).orElseThrow();
        assertThat(persisted.getRequireSafeExamBrowser()).isFalse();
        assertThat(persisted.getRequireCamera()).isTrue();
        assertThat(persisted.getRequireMicrophone()).isTrue();
        assertThat(persisted.getRequireScreenShare()).isFalse();

        // Update exam title & duration and confirm require_safe_exam_browser stays false and settings persist
        mockMvc.perform(put("/api/examinations/" + examId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "NO-SEB-DEFAULT-01"),
                                Map.entry("title", "Updated Browser Native Exam"),
                                Map.entry("durationMinutes", 60),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 5),
                                Map.entry("startTime", LocalDateTime.now().plusHours(2).withNano(0).toString()),
                                Map.entry("endTime", LocalDateTime.now().plusHours(4).withNano(0).toString()),
                                Map.entry("requireIdVerification", true),
                                Map.entry("requireCamera", true),
                                Map.entry("requireMicrophone", true),
                                Map.entry("requireScreenShare", false),
                                Map.entry("tabSwitchPolicy", "WARN"),
                                Map.entry("maxTabSwitches", 4),
                                Map.entry("questionIds", List.of(anyQ.getId()))
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Updated Browser Native Exam"))
                .andExpect(jsonPath("$.data.durationMinutes").value(60));

        Boolean dbFlagAfterUpdate = jdbcTemplate.queryForObject(
                "SELECT require_safe_exam_browser FROM examinations WHERE id = ?", Boolean.class, examId);
        assertThat(dbFlagAfterUpdate).isFalse();
    }

    @Test
    void bulkStudentPhotoFolderUploadHandlesNormalizationDuplicatesOverwriteAndInvalidFiles() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        MvcResult unlockRes = mockMvc.perform(post("/api/master-sheets/unlock")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"Officer@123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String unlockToken = objectMapper.readTree(unlockRes.getResponse().getContentAsString())
                .path("data").path("masterSheetAccessToken").asText();
        if (unlockToken == null || unlockToken.isBlank()) {
            unlockToken = objectMapper.readTree(unlockRes.getResponse().getContentAsString())
                    .path("data").path("accessToken").asText();
        }

        // Find two active students in the authoritative active Master Sheet
        MvcResult statusRes = mockMvc.perform(get("/api/student-photos/status")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode studentsNode = objectMapper.readTree(statusRes.getResponse().getContentAsString()).path("data").path("students");
        assertThat(studentsNode.size()).isGreaterThanOrEqualTo(2);
        String code1 = studentsNode.get(0).path("studentCode").asText();
        String code2 = studentsNode.get(1).path("studentCode").asText();
        String name1 = studentsNode.get(0).path("fullName").asText();

        byte[] jpgBytes = makeValidImageBytes("jpg", Color.BLUE);
        byte[] pngBytes = makeValidImageBytes("png", Color.GREEN);
        byte[] badBytes = "not-an-image-payload".getBytes(StandardCharsets.UTF_8);

        // 1. Folder upload with uppercase extension, double extension (code2.jpg.jpg), unmatched roll, student-name filename, and corrupt image
        MvcResult res1 = mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(new MockMultipartFile("files", "photos/" + code1 + ".JPG", "image/jpeg", jpgBytes))
                        .file(new MockMultipartFile("files", "photos/" + code2 + ".jpg.jpg", "image/jpeg", jpgBytes))
                        .file(new MockMultipartFile("files", "photos/999999.jpg", "image/jpeg", jpgBytes))
                        .file(new MockMultipartFile("files", "photos/" + name1 + ".jpg", "image/jpeg", jpgBytes))
                        .file(new MockMultipartFile("files", "photos/" + code1 + "_corrupt.jpg", "image/jpeg", badBytes))
                        .param("overwrite", "false")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uploadedCount").value(2))
                .andExpect(jsonPath("$.data.unmatchedCount").value(3))
                .andReturn();

        JsonNode results1 = objectMapper.readTree(res1.getResponse().getContentAsString()).path("data").path("results");
        assertThat(results1.toString()).contains("double image extension normalized");
        assertThat(studentPhotoRepository.findByStudentCodeIgnoreCase(code1)).isPresent();
        assertThat(studentPhotoRepository.findByStudentCodeIgnoreCase(code2)).isPresent();

        // 2. Existing photo with overwrite=false (default!) must SKIP, not overwrite
        mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(new MockMultipartFile("files", code1 + ".png", "image/png", pngBytes))
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uploadedCount").value(0))
                .andExpect(jsonPath("$.data.replacedCount").value(0))
                .andExpect(jsonPath("$.data.skippedExistingCount").value(1));

        // 3. Duplicate roll numbers in the same upload batch reject ALL conflicting files (never picks one arbitrarily)
        mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(new MockMultipartFile("files", code1 + ".jpg", "image/jpeg", jpgBytes))
                        .file(new MockMultipartFile("files", code1 + ".png", "image/png", pngBytes))
                        .param("overwrite", "true")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.replacedCount").value(0))
                .andExpect(jsonPath("$.data.duplicateCount").value(2));

        // 4. Corrupt/unreadable file with a real roll number is flagged INVALID without stopping valid sibling upload
        mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(new MockMultipartFile("files", code1 + ".jpg", "image/jpeg", badBytes))
                        .file(new MockMultipartFile("files", code2 + ".png", "image/png", pngBytes))
                        .param("overwrite", "true")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.invalidCount").value(1))
                .andExpect(jsonPath("$.data.replacedCount").value(1));
    }

    @Test
    void questionSourceAttributionMetadataPersistsAndSyncsDistributionSummary() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");

        StudyMaterial sm = new StudyMaterial();
        sm.setTitle("Multi-Document Assessment Job");
        sm.setSubject("Multi-Document Assessment");
        sm.setSourceType(StudyMaterialSourceType.MULTI_DOCUMENT);
        sm.setFileUrl("/uploads/study-materials/multi.pdf");
        sm.setOriginalFilename("docA.pdf, docB.pdf");
        sm.setRequestedQuantity(2);
        sm.setTargetDifficulty("MIXED");
        sm.setAiJobStatus(AiJobStatus.COMPLETED);
        sm.setDocumentsMetadataJson("[{\"docId\":\"doc-1\",\"filename\":\"docA.pdf\",\"status\":\"EXTRACTED\",\"plannedQuestions\":1,\"generatedQuestions\":0},"
                + "{\"docId\":\"doc-2\",\"filename\":\"docB.pdf\",\"status\":\"EXTRACTED\",\"plannedQuestions\":1,\"generatedQuestions\":0}]");
        sm = studyMaterialRepository.save(sm);

        Question qa = new Question();
        qa.setSubject("Multi-Document Assessment");
        qa.setTopic("CDLL");
        qa.setDifficulty(DifficultyLevel.EASY);
        qa.setQuestionType(QuestionType.MCQ);
        qa.setQuestionText("Which pointer links the tail node back to the head in a CDLL?");
        qa.setMarks(2);
        qa.setSourceType(QuestionSourceType.AI_GENERATED);
        qa.setApprovalStatus(ApprovalStatus.DRAFT);
        qa.setAiJobId(sm.getId());
        qa.setQuestionOrder(1);
        qa.setSourceDocumentId("doc-1");
        qa.setSourceDocumentName("docA.pdf");
        qa.setSourceTopic("CDLL");
        qa.setSourceChunkRef("chunk-1");
        questionRepository.save(qa);

        Question qb = new Question();
        qb.setSubject("Multi-Document Assessment");
        qb.setTopic("Kirchhoff Laws");
        qb.setDifficulty(DifficultyLevel.EASY);
        qb.setQuestionType(QuestionType.MCQ);
        qb.setQuestionText("Which conservation law underlies Kirchhoff's Current Law?");
        qb.setMarks(2);
        qb.setSourceType(QuestionSourceType.AI_GENERATED);
        qb.setApprovalStatus(ApprovalStatus.DRAFT);
        qb.setAiJobId(sm.getId());
        qb.setQuestionOrder(2);
        qb.setSourceDocumentId("doc-2");
        qb.setSourceDocumentName("docB.pdf");
        qb.setSourceTopic("Kirchhoff Laws");
        qb.setSourceChunkRef("chunk-1");
        questionRepository.save(qb);

        mockMvc.perform(get("/api/study-materials/" + sm.getId())
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.distributionSummary['docA.pdf']").value(1))
                .andExpect(jsonPath("$.data.distributionSummary['docB.pdf']").value(1))
                .andExpect(jsonPath("$.data.documents[0].generatedQuestions").value(1))
                .andExpect(jsonPath("$.data.documents[1].generatedQuestions").value(1))
                .andExpect(jsonPath("$.data.draftQuestions[0].sourceDocumentId").value("doc-1"))
                .andExpect(jsonPath("$.data.draftQuestions[0].sourceDocumentName").value("docA.pdf"))
                .andExpect(jsonPath("$.data.draftQuestions[0].sourceTopic").value("CDLL"))
                .andExpect(jsonPath("$.data.draftQuestions[0].sourceChunkRef").value("chunk-1"))
                .andExpect(jsonPath("$.data.draftQuestions[1].sourceDocumentId").value("doc-2"))
                .andExpect(jsonPath("$.data.draftQuestions[1].sourceDocumentName").value("docB.pdf"))
                .andExpect(jsonPath("$.data.draftQuestions[1].sourceTopic").value("Kirchhoff Laws"))
                .andExpect(jsonPath("$.data.draftQuestions[1].sourceChunkRef").value("chunk-1"));
    }
}
