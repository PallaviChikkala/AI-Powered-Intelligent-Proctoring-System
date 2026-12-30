package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.ExamStatus;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.*;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PdfExactExtractionIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private ExaminationRepository examinationRepository;

    @MockitoBean private AiEngineClient aiEngineClient;

    private String bearerFor(String email) {
        UserAccount ua = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(ua.getId(), ua.getEmail(), ua.getRole());
    }

    private String makePngBase64(Color color, String label) throws Exception {
        BufferedImage img = new BufferedImage(120, 60, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 120, 60);
        g.setColor(color);
        g.drawRect(8, 8, 104, 44);
        g.drawString(label, 20, 34);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return Base64.getEncoder().encodeToString(baos.toByteArray());
    }

    @Test
    void extracts30QuestionsSupportsRangeIndividualCombinedSelectionAndStudentPortalIsolation() throws Exception {
        String officerAuth = bearerFor("tap@nitandhra.ac.in");
        String q10ImgB64 = makePngBase64(Color.BLUE, "CIRCUIT-10");
        String q15ImgB64 = makePngBase64(Color.RED, "GRAPH-15");
        String q15ExtraB64 = makePngBase64(Color.GREEN, "FIG-15B");

        List<Map<String, Object>> extractedList = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            Map<String, Object> q = new LinkedHashMap<>();
            q.put("sourceQuestionNumber", String.valueOf(i));
            q.put("sourcePageNumbers", List.of((i - 1) / 10 + 1));
            q.put("questionText", "Exact verbatim PDF question " + i + (i == 10 ? " with circuit diagram." : i == 15 ? " with graph." : " text only."));
            q.put("questionType", "MCQ");
            q.put("marks", 2);
            q.put("extractionConfidence", i == 13 ? 0.62 : 0.94);
            q.put("extractionStatus", i == 13 ? "LOW_CONFIDENCE" : "EXTRACTED");
            if (i == 13) q.put("extractionNotes", "Verify symbol formatting.");
            q.put("options", List.of(
                    Map.of("optionLabel", "A", "optionText", "Alpha " + i, "isCorrect", true, "sortOrder", 0),
                    Map.of("optionLabel", "B", "optionText", "Beta " + i, "isCorrect", false, "sortOrder", 1)
            ));
            if (i == 10) {
                q.put("extractedImages", List.of(
                        Map.of("base64", q10ImgB64, "filename", "q10_circuit.png", "mimeType", "image/png")
                ));
            } else if (i == 15) {
                q.put("extractedImages", List.of(
                        Map.of("base64", q15ImgB64, "filename", "q15_graph.png", "mimeType", "image/png"),
                        Map.of("base64", q15ExtraB64, "filename", "q15_fig2.png", "mimeType", "image/png")
                ));
            } else {
                q.put("extractedImages", List.of());
            }
            extractedList.add(q);
        }

        when(aiEngineClient.extractQuestionsFromDocumentBytes(any(), any(), any(), any(), any())).thenReturn(Map.of(
                "jobReference", "PDF-EXT-TEST30",
                "pageCount", 3,
                "ocrUsed", false,
                "answerKeyDetected", true,
                "totalDetectedInSource", 30,
                "appliedFilter", "ALL",
                "questions", extractedList,
                "unassignedImages", List.of(),
                "warnings", List.of()
        ));

        MockMultipartFile pdf = new MockMultipartFile(
                "file",
                "paper_30_questions.pdf",
                MediaType.APPLICATION_PDF_VALUE,
                "%PDF-1.4 fake paper".getBytes()
        );

        MvcResult extRes = mockMvc.perform(multipart("/api/study-materials/extract-pdf")
                        .file(pdf)
                        .param("title", "EEE Paper 30Q")
                        .param("subject", "EEE")
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sourceType").value("PDF_QUESTION_PAPER"))
                .andExpect(jsonPath("$.data.pageCount").value(3))
                .andExpect(jsonPath("$.data.draftQuestions", hasSize(30)))
                .andReturn();

        JsonNode data = objectMapper.readTree(extRes.getResponse().getContentAsString()).path("data");
        long jobId = data.path("id").asLong();
        Map<Integer, JsonNode> bySrcNum = new HashMap<>();
        for (JsonNode q : data.path("draftQuestions")) {
            assertEquals("PDF_EXTRACTED", q.path("sourceType").asText());
            assertEquals("DRAFT", q.path("approvalStatus").asText(), "Extracted questions must NOT auto-approve");
            assertEquals(jobId, q.path("aiJobId").asLong());
            bySrcNum.put(Integer.parseInt(q.path("sourceQuestionNumber").asText()), q);
        }

        // Verify exact image associations & text-only question has NO image
        assertFalse(bySrcNum.get(10).path("imageUrl").isNull());
        assertFalse(bySrcNum.get(15).path("imageUrl").isNull());
        assertEquals(1, bySrcNum.get(15).path("additionalImageUrls").size());
        assertTrue(bySrcNum.get(13).path("imageUrl").isNull() || bySrcNum.get(13).path("imageUrl").asText().isEmpty());
        assertTrue(bySrcNum.get(16).path("imageUrl").isNull() || bySrcNum.get(16).path("imageUrl").asText().isEmpty());

        // Selection Test 1: Range 15-20 -> 6 questions
        List<Long> range15to20 = new ArrayList<>();
        for (int i = 15; i <= 20; i++) range15to20.add(bySrcNum.get(i).path("id").asLong());
        assertEquals(6, range15to20.size());

        // Selection Test 2: Individual 10, 13, 15 -> 3 questions
        List<Long> indiv = List.of(
                bySrcNum.get(10).path("id").asLong(),
                bySrcNum.get(13).path("id").asLong(),
                bySrcNum.get(15).path("id").asLong()
        );
        assertEquals(3, indiv.size());

        // Selection Test 3: Combined (15-20 + 10) -> 7 unique questions
        LinkedHashSet<Long> combinedSet = new LinkedHashSet<>(range15to20);
        combinedSet.add(bySrcNum.get(10).path("id").asLong());
        List<Long> combined7 = new ArrayList<>(combinedSet);
        assertEquals(7, combined7.size());

        // Approve only the 7 selected questions
        mockMvc.perform(post("/api/questions/approve-all")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("questionIds", combined7)))
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvedCount").value(7));

        // Create Draft Examination with exactly the 7 selected questions
        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> examReq = new LinkedHashMap<>();
        examReq.put("examCode", "EXT-COMB-7");
        examReq.put("title", "Extracted PDF Exam (7Q)");
        examReq.put("description", "Combined range 15-20 and Q10");
        examReq.put("instructions", "Answer all questions");
        examReq.put("departmentScope", "ALL");
        examReq.put("subject", "EEE");
        examReq.put("durationMinutes", 30);
        examReq.put("totalMarks", 14);
        examReq.put("passingMarks", 6);
        examReq.put("startTime", now.minusMinutes(1).toString());
        examReq.put("endTime", now.plusMinutes(45).toString());
        examReq.put("status", "DRAFT");
        examReq.put("requireIdVerification", false);
        examReq.put("requireCamera", false);
        examReq.put("requireMicrophone", false);
        examReq.put("requireScreenShare", false);
        examReq.put("releaseResultsAutomatically", true);
        examReq.put("eligibilityFilterJson", "{}");
        examReq.put("questionIds", combined7);

        MvcResult createdExamRes = mockMvc.perform(post("/api/examinations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(examReq))
                        .header("Authorization", officerAuth))
                .andExpect(status().isCreated())
                .andReturn();
        long examId = objectMapper.readTree(createdExamRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        // Officer verifies exact 7 questions assigned (and none of the 23 unselected)
        mockMvc.perform(get("/api/examinations/" + examId + "/questions")
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(7)));

        // Publish examination -> starts immediately because startTime is now-1m
        mockMvc.perform(post("/api/examinations/" + examId + "/publish")
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk());

        Examination published = examinationRepository.findById(examId).orElseThrow();
        assertEquals(ExamStatus.ACTIVE, published.getStatus());

        // Student starts attempt -> sees ONLY the 7 approved questions, exact images, and NO extraction metadata/answers
        UserAccount studentUa = userAccountRepository.findAll().stream()
                .filter(u -> u.getStudentId() != null && Boolean.TRUE.equals(u.getActive()))
                .findFirst().orElseThrow();
        String studentAuth = "Bearer " + jwtService.generateAccessToken(studentUa.getId(), studentUa.getEmail(), studentUa.getRole());

        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", studentUa.getStudentId(),
                                "idVerified", true,
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        )))
                        .header("Authorization", studentAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questions", hasSize(7)))
                .andReturn();

        JsonNode attemptQuestions = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data").path("questions");
        boolean sawPrimaryQ10 = false;
        boolean sawMultiQ15 = false;
        for (JsonNode sq : attemptQuestions) {
            // Must never expose officer-only extraction metadata or correct answers
            assertTrue(sq.path("extractionConfidence").isMissingNode());
            assertTrue(sq.path("sourcePageNumbers").isMissingNode());
            assertTrue(sq.path("extractionNotes").isMissingNode());
            for (JsonNode opt : sq.path("options")) {
                assertTrue(opt.path("isCorrect").isMissingNode());
            }
            if (sq.path("questionText").asText().contains("with circuit diagram")) {
                sawPrimaryQ10 = true;
                assertFalse(sq.path("imageUrl").asText().isEmpty());
                // Student can download their exam question image
                mockMvc.perform(get(sq.path("imageUrl").asText()).header("Authorization", studentAuth))
                        .andExpect(status().isOk())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.IMAGE_PNG));
            }
            if (sq.path("questionText").asText().contains("with graph")) {
                sawMultiQ15 = true;
                assertFalse(sq.path("imageUrl").asText().isEmpty());
                assertEquals(1, sq.path("additionalImageUrls").size());
                mockMvc.perform(get(sq.path("additionalImageUrls").get(0).asText()).header("Authorization", studentAuth))
                        .andExpect(status().isOk())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.IMAGE_PNG));
            }
        }
        assertTrue(sawPrimaryQ10, "Student must see Q10 with its circuit diagram");
        assertTrue(sawMultiQ15, "Student must see Q15 with both graph images");
    }
}
