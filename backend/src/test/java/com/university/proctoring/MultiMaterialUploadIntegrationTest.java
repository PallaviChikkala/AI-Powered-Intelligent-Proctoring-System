package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.StudyMaterialRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MultiMaterialUploadIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudyMaterialRepository studyMaterialRepository;

    @MockBean private AiEngineClient aiEngineClient;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    @SuppressWarnings("unchecked")
    void forwardsPptxPdfDocxTxtTogetherSkipsSingleBadFileAndPersistsLargeExtractedText() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");

        // Build >70KB extractedText to confirm LONGTEXT column handles large multi-document payloads
        String largeText = "=== SOURCE: deck1.pptx (doc-1) ===\n" + "Circular doubly linked list concept details. ".repeat(1800);
        when(aiEngineClient.generateQuestionsSync(anyList(), anyString(), anyInt(), anyString(), any(), anyInt(), any(), any()))
                .thenReturn(Map.of(
                        "jobReference", "AI-SYNC-TESTMULTI",
                        "extractedText", largeText,
                        "documents", List.of(
                                Map.of("docId", "doc-1", "filename", "12.DS Linear List-CDLL.pptx", "status", "EXTRACTED", "plannedQuestions", 1, "generatedQuestions", 1, "topics", List.of("CDLL")),
                                Map.of("docId", "doc-2", "filename", "13.Tree-Binary Tree-General Tree.pptx", "status", "EXTRACTED", "plannedQuestions", 1, "generatedQuestions", 1, "topics", List.of("Binary Tree")),
                                Map.of("docId", "doc-3", "filename", "Kirchhoff Law.pdf", "status", "EXTRACTED", "plannedQuestions", 1, "generatedQuestions", 1, "topics", List.of("Kirchhoff Law"))
                        ),
                        "questions", List.of(
                                Map.ofEntries(
                                        Map.entry("subject", "Multi-Document Assessment"),
                                        Map.entry("topic", "CDLL"),
                                        Map.entry("difficulty", "EASY"),
                                        Map.entry("questionType", "MCQ"),
                                        Map.entry("questionText", "Which pointer connects the tail back to the head in a CDLL?"),
                                        Map.entry("marks", 2),
                                        Map.entry("sourceDocumentId", "doc-1"),
                                        Map.entry("sourceDocument", "12.DS Linear List-CDLL.pptx"),
                                        Map.entry("sourceTopic", "CDLL"),
                                        Map.entry("sourceChunkRef", "chunk-1"),
                                        Map.entry("options", List.of(
                                                Map.of("optionLabel", "A", "optionText", "Next pointer of tail", "isCorrect", true, "sortOrder", 0),
                                                Map.of("optionLabel", "B", "optionText", "Null terminator", "isCorrect", false, "sortOrder", 1)
                                        ))
                                ),
                                Map.ofEntries(
                                        Map.entry("subject", "Multi-Document Assessment"),
                                        Map.entry("topic", "Binary Tree"),
                                        Map.entry("difficulty", "EASY"),
                                        Map.entry("questionType", "MCQ"),
                                        Map.entry("questionText", "What is the maximum outdegree of any node in a binary tree?"),
                                        Map.entry("marks", 2),
                                        Map.entry("sourceDocumentId", "doc-2"),
                                        Map.entry("sourceDocument", "13.Tree-Binary Tree-General Tree.pptx"),
                                        Map.entry("sourceTopic", "Binary Tree"),
                                        Map.entry("sourceChunkRef", "chunk-1"),
                                        Map.entry("options", List.of(
                                                Map.of("optionLabel", "A", "optionText", "2", "isCorrect", true, "sortOrder", 0),
                                                Map.of("optionLabel", "B", "optionText", "4", "isCorrect", false, "sortOrder", 1)
                                        ))
                                ),
                                Map.ofEntries(
                                        Map.entry("subject", "Multi-Document Assessment"),
                                        Map.entry("topic", "Kirchhoff Law"),
                                        Map.entry("difficulty", "EASY"),
                                        Map.entry("questionType", "MCQ"),
                                        Map.entry("questionText", "Which conservation law governs Kirchhoff's Current Law?"),
                                        Map.entry("marks", 2),
                                        Map.entry("sourceDocumentId", "doc-3"),
                                        Map.entry("sourceDocument", "Kirchhoff Law.pdf"),
                                        Map.entry("sourceTopic", "Kirchhoff Law"),
                                        Map.entry("sourceChunkRef", "chunk-1"),
                                        Map.entry("options", List.of(
                                                Map.of("optionLabel", "A", "optionText", "Conservation of charge", "isCorrect", true, "sortOrder", 0),
                                                Map.of("optionLabel", "B", "optionText", "Conservation of mass", "isCorrect", false, "sortOrder", 1)
                                        ))
                                )
                        )
                ));

        byte[] content = "dummy document content".getBytes(StandardCharsets.UTF_8);
        MvcResult uploadRes = mockMvc.perform(multipart("/api/study-materials/upload")
                        .file(new MockMultipartFile("files", "12.DS Linear List-CDLL.pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", content))
                        .file(new MockMultipartFile("files", "13.Tree-Binary Tree-General Tree.pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", content))
                        .file(new MockMultipartFile("files", "Kirchhoff Law.pdf", "application/pdf", content))
                        .file(new MockMultipartFile("files", "Unsupported.odt", "application/octet-stream", content))
                        .param("subject", "Multi-Document Assessment")
                        .param("quantity", "3")
                        .param("difficulty", "MIXED")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();

        // Confirm ALL 3 valid files (including both .pptx!) were forwarded to AiEngineClient despite Unsupported.odt
        ArgumentCaptor<List<MultipartFile>> filesCaptor = ArgumentCaptor.forClass(List.class);
        verify(aiEngineClient).generateQuestionsSync(filesCaptor.capture(), anyString(), anyInt(), anyString(), any(), anyInt(), any(), any());
        assertThat(filesCaptor.getValue()).hasSize(3);
        assertThat(filesCaptor.getValue().stream().map(MultipartFile::getOriginalFilename).toList())
                .containsExactly("12.DS Linear List-CDLL.pptx", "13.Tree-Binary Tree-General Tree.pptx", "Kirchhoff Law.pdf");

        JsonNode data = objectMapper.readTree(uploadRes.getResponse().getContentAsString()).path("data");
        long jobId = data.path("id").asLong();
        assertThat(data.path("documents").size()).isEqualTo(4); // 3 extracted + 1 failed Unsupported.odt
        assertThat(data.path("distributionSummary").path("12.DS Linear List-CDLL.pptx").asInt()).isEqualTo(1);
        assertThat(data.path("distributionSummary").path("13.Tree-Binary Tree-General Tree.pptx").asInt()).isEqualTo(1);
        assertThat(data.path("distributionSummary").path("Kirchhoff Law.pdf").asInt()).isEqualTo(1);
        assertThat(data.path("warnings").toString()).contains("Unsupported.odt");

        // Reload from DB and verify source attribution & large extractedText persisted intact
        assertThat(studyMaterialRepository.findById(jobId).orElseThrow().getExtractedText().length()).isGreaterThan(70000);
        MvcResult reloadRes = mockMvc.perform(get("/api/study-materials/" + jobId)
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode reloaded = objectMapper.readTree(reloadRes.getResponse().getContentAsString()).path("data");
        assertThat(reloaded.path("draftQuestions").get(0).path("sourceDocumentName").asText()).isEqualTo("12.DS Linear List-CDLL.pptx");
        assertThat(reloaded.path("draftQuestions").get(1).path("sourceDocumentName").asText()).isEqualTo("13.Tree-Binary Tree-General Tree.pptx");
        assertThat(reloaded.path("draftQuestions").get(2).path("sourceDocumentName").asText()).isEqualTo("Kirchhoff Law.pdf");
    }

    @Test
    void allInvalidFilesReturnMeaningfulBadRequest() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        mockMvc.perform(multipart("/api/study-materials/upload")
                        .file(new MockMultipartFile("files", "notes.odt", "application/octet-stream", "x".getBytes()))
                        .file(new MockMultipartFile("files", "archive.zip", "application/zip", "x".getBytes()))
                        .param("subject", "Invalid Test")
                        .param("quantity", "3")
                        .header("Authorization", officerToken))
                .andExpect(status().isBadRequest());
    }
}
