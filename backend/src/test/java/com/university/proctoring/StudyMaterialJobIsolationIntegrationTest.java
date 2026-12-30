package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Admin;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.QuestionOption;
import com.university.proctoring.entity.StudyMaterial;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.AiJobStatus;
import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import com.university.proctoring.entity.enums.QuestionType;
import com.university.proctoring.entity.enums.StudyMaterialSourceType;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.AdminRepository;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.StudyMaterialRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StudyMaterialJobIsolationIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AdminRepository adminRepository;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudyMaterialRepository studyMaterialRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private JwtService jwtService;

    @MockitoBean private AiEngineClient aiEngineClient;

    private String officerAuth;
    private Long historicalJobId;

    @BeforeEach
    void setup() {
        UserAccount ua = userAccountRepository.findByEmailIgnoreCase("tap@nitandhra.ac.in").orElseThrow();
        officerAuth = "Bearer " + jwtService.generateAccessToken(ua.getId(), ua.getEmail(), ua.getRole());
        Admin officer = adminRepository.findById(ua.getAdminId()).orElseThrow();

        // Seed an unrelated historical job with 4 approved Binary Trees questions
        StudyMaterial oldJob = new StudyMaterial();
        oldJob.setTitle("Old DSA Material");
        oldJob.setSubject("Data Structures & Algorithms");
        oldJob.setSourceType(StudyMaterialSourceType.PDF);
        oldJob.setFileUrl("/uploads/old-dsa.pdf");
        oldJob.setOriginalFilename("trees.pdf");
        oldJob.setRequestedQuantity(4);
        oldJob.setTargetDifficulty("MEDIUM");
        oldJob.setAiJobStatus(AiJobStatus.COMPLETED);
        oldJob.setUploadedBy(officer);
        oldJob = studyMaterialRepository.save(oldJob);
        historicalJobId = oldJob.getId();

        for (int i = 1; i <= 4; i++) {
            Question q = new Question();
            q.setSubject("Data Structures & Algorithms");
            q.setTopic("Binary Trees");
            q.setDifficulty(DifficultyLevel.EASY);
            q.setQuestionType(QuestionType.MCQ);
            q.setQuestionText("Binary Trees historical question " + i);
            q.setMarks(2);
            q.setSourceType(QuestionSourceType.AI_GENERATED);
            q.setApprovalStatus(ApprovalStatus.APPROVED);
            q.setAiJobId(historicalJobId);
            q.setCreatedBy(officer);
            QuestionOption a = new QuestionOption();
            a.setQuestion(q); a.setOptionLabel("A"); a.setOptionText("BST"); a.setIsCorrect(true); a.setSortOrder(0);
            QuestionOption b = new QuestionOption();
            b.setQuestion(q); b.setOptionLabel("B"); b.setOptionText("Heap"); b.setIsCorrect(false); b.setSortOrder(1);
            q.getOptions().addAll(List.of(a, b));
            questionRepository.save(q);
        }
    }

    @Test
    void uploadGeneratesSixIsolatedDraftQuestionsAndRestoresStateAfterApprovalsAndHealthCheck() throws Exception {
        // 1. Health endpoint reports UP accurately
        when(aiEngineClient.checkHealth()).thenReturn(Map.of(
                "up", true,
                "status", "UP",
                "questionGeneratorReady", true,
                "ocrAvailable", true,
                "url", "http://127.0.0.1:8000"
        ));

        mockMvc.perform(get("/api/study-materials/ai-health")
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.up").value(true))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.questionGeneratorReady").value(true))
                .andExpect(jsonPath("$.data.ocrAvailable").value(true));

        // 2. Upload Kirchhoff's Laws PDF generating 6 fresh draft questions
        List<Map<String, Object>> fakeGenerated = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            fakeGenerated.add(Map.of(
                    "subject", "EEE",
                    "topic", "Kirchhoff's Law",
                    "difficulty", "EASY",
                    "questionType", "MCQ",
                    "questionText", "Kirchhoff's Laws question #" + i + " about KCL/KVL loop currents.",
                    "marks", 2,
                    "options", List.of(
                            Map.of("optionLabel", "A", "optionText", "Conservation of charge", "isCorrect", true, "sortOrder", 0),
                            Map.of("optionLabel", "B", "optionText", "Conservation of mass", "isCorrect", false, "sortOrder", 1)
                    )
            ));
        }

        when(aiEngineClient.generateQuestionsSync(anyList(), anyString(), eq(6), anyString(), any(), anyInt(), any(), any()))
                .thenReturn(Map.of(
                        "jobReference", "AI-SYNC-TEST-KCL",
                        "extractedText", "Kirchhoff's Current Law and Voltage Law...",
                        "questions", fakeGenerated
                ));

        MockMultipartFile pdf = new MockMultipartFile(
                "files",
                "Kirchhoffs_Laws_Study_Material.pdf",
                MediaType.APPLICATION_PDF_VALUE,
                "%PDF-1.4 dummy Kirchhoff content".getBytes()
        );

        MvcResult uploadRes = mockMvc.perform(multipart("/api/study-materials/upload")
                        .file(pdf)
                        .param("title", "Kirchhoff Laws")
                        .param("subject", "EEE")
                        .param("quantity", "6")
                        .param("difficulty", "EASY")
                        .param("marksPerQuestion", "2")
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftQuestions", hasSize(6)))
                .andReturn();

        JsonNode uploadJson = objectMapper.readTree(uploadRes.getResponse().getContentAsString()).path("data");
        long newJobId = uploadJson.path("id").asLong();
        assertNotEquals(historicalJobId, newJobId);

        List<Long> newQuestionIds = new ArrayList<>();
        for (JsonNode qNode : uploadJson.path("draftQuestions")) {
            assertEquals(newJobId, qNode.path("aiJobId").asLong(), "Every question must reference the new job ID");
            assertEquals("DRAFT", qNode.path("approvalStatus").asText());
            assertFalse(qNode.path("questionText").asText().toLowerCase().contains("binary trees"));
            newQuestionIds.add(qNode.path("id").asLong());
        }
        assertEquals(6, newQuestionIds.size());

        // 3. Reloading by job ID returns strictly those 6 draft questions (none of the 4 Binary Trees questions)
        mockMvc.perform(get("/api/study-materials/" + newJobId)
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftQuestions", hasSize(6)))
                .andExpect(jsonPath("$.data.draftQuestions[*].aiJobId", everyItem(equalTo((int) newJobId))))
                .andExpect(jsonPath("$.data.draftQuestions[*].approvalStatus", everyItem(equalTo("DRAFT"))));

        // 4. Approve 2 questions -> 4 remain DRAFT, 2 are APPROVED for this job
        mockMvc.perform(patch("/api/questions/" + newQuestionIds.get(0) + "/approval?status=APPROVED")
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/questions/" + newQuestionIds.get(1) + "/approval?status=APPROVED")
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk());

        MvcResult midReload = mockMvc.perform(get("/api/study-materials/" + newJobId)
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode midQs = objectMapper.readTree(midReload.getResponse().getContentAsString()).path("data").path("draftQuestions");
        long midDraft = 0, midApproved = 0;
        for (JsonNode q : midQs) {
            if ("DRAFT".equals(q.path("approvalStatus").asText())) midDraft++;
            if ("APPROVED".equals(q.path("approvalStatus").asText())) midApproved++;
        }
        assertEquals(4, midDraft);
        assertEquals(2, midApproved);

        // 5. Approve remaining 4 via bulk approve -> 0 DRAFT, 6 APPROVED for this job
        List<Long> remainingFour = newQuestionIds.subList(2, 6);
        mockMvc.perform(post("/api/questions/approve-all")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("questionIds", remainingFour)))
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvedCount").value(4));

        mockMvc.perform(get("/api/study-materials/" + newJobId)
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftQuestions", hasSize(6)))
                .andExpect(jsonPath("$.data.draftQuestions[*].approvalStatus", everyItem(equalTo("APPROVED"))));

        // Historical job still untouched with 4 approved Binary Trees questions
        mockMvc.perform(get("/api/study-materials/" + historicalJobId)
                        .header("Authorization", officerAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftQuestions", hasSize(4)))
                .andExpect(jsonPath("$.data.draftQuestions[*].topic", everyItem(equalTo("Binary Trees"))));
    }
}
