package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@TestPropertySource(properties = {
        "app.storage.local-dir=build/tmp/test-option-uploads",
        "app.storage.scan-fallback-dirs=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MixedOptionContentIntegrationTest {

    // Minimal valid 1x1 PNG bytes
    private static final byte[] TINY_PNG = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x02, 0x00, 0x00, 0x00, (byte) 0x90, 0x77, 0x53, (byte) 0xDE,
            0x00, 0x00, 0x00, 0x0C, 0x49, 0x44, 0x41, 0x54,
            0x08, (byte) 0xD7, 0x63, (byte) 0xF8, (byte) 0xCF, (byte) 0xC0, 0x00, 0x00,
            0x03, 0x01, 0x01, 0x00, 0x18, (byte) 0xDD, (byte) 0x8D, (byte) 0xB0,
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
            (byte) 0xAE, 0x42, 0x60, (byte) 0x82
    };

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private ExaminationRepository examinationRepository;
    @Autowired private ExamQuestionRepository examQuestionRepository;
    @Autowired private ExamAttemptRepository examAttemptRepository;
    @Autowired private ExamResultRepository examResultRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void mixedTextAndImageOptionsPersistRenderInExamAndReviewAndBlockCorruptApproval() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        Student student = studentRepository.findByStudentCode("UNI2026CS001").orElseThrow();
        String studentToken = bearerFor(student.getEmail());

        // 1. Create a draft MCQ with a corrupted glyph in option A -> approval MUST be rejected!
        MvcResult createdRes = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subject", "Control Systems",
                                "topic", "Bode Plot",
                                "difficulty", "MEDIUM",
                                "questionType", "MCQ",
                                "questionText", "Identify the transfer function $G(s)$.",
                                "marks", 2,
                                "approvalStatus", "DRAFT",
                                "options", List.of(
                                        Map.of("optionLabel", "A", "optionText", "y_{t} \ufffd 0.866\ue012j0.5", "isCorrect", true, "sortOrder", 0),
                                        Map.of("optionLabel", "B", "optionText", "$G(s) = \\frac{s}{\\omega_0}$", "isCorrect", false, "sortOrder", 1)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long qId = objectMapper.readTree(createdRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(patch("/api/questions/" + qId + "/approval")
                        .param("status", "APPROVED")
                        .header("Authorization", officerToken))
                .andExpect(status().isBadRequest());

        // 2. Upload two option images for this question
        MvcResult up1 = mockMvc.perform(multipart("/api/questions/" + qId + "/option-image")
                        .file(new MockMultipartFile("file", "frac_a1.png", "image/png", TINY_PNG))
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        String imgUrl1 = objectMapper.readTree(up1.getResponse().getContentAsString()).path("data").path("publicUrl").asText();

        MvcResult up2 = mockMvc.perform(multipart("/api/questions/" + qId + "/option-image")
                        .file(new MockMultipartFile("file", "frac_b1.png", "image/png", TINY_PNG))
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        String imgUrl2 = objectMapper.readTree(up2.getResponse().getContentAsString()).path("data").path("publicUrl").asText();

        // 3. Update question with:
        //    - Option A: ordered text -> image -> text (mixed!)
        //    - Option B: image-only option!
        //    - Option C: multiple images in one option!
        //    - Initially Option A has needsReview=true -> approval MUST still be blocked!
        Map<String, Object> updateBodyFlagged = Map.of(
                "subject", "Control Systems",
                "topic", "Bode Plot",
                "difficulty", "MEDIUM",
                "questionType", "MCQ",
                "questionText", "Identify the transfer function $G(s)$.",
                "marks", 2,
                "approvalStatus", "DRAFT",
                "options", List.of(
                        Map.of(
                                "optionLabel", "A",
                                "optionText", "G(s) = for s > 0",
                                "needsReview", true,
                                "reviewReason", "Verify nested fraction",
                                "isCorrect", true,
                                "sortOrder", 0,
                                "contentBlocks", List.of(
                                        Map.of("type", "text", "text", "G(s) ="),
                                        Map.of("type", "image", "url", imgUrl1, "originalName", "frac_a1.png"),
                                        Map.of("type", "text", "text", "for s > 0")
                                )
                        ),
                        Map.of(
                                "optionLabel", "B",
                                "optionText", "",
                                "isCorrect", false,
                                "sortOrder", 1,
                                "contentBlocks", List.of(
                                        Map.of("type", "image", "url", imgUrl2, "originalName", "frac_b1.png")
                                )
                        ),
                        Map.of(
                                "optionLabel", "C",
                                "optionText", "",
                                "isCorrect", false,
                                "sortOrder", 2,
                                "contentBlocks", List.of(
                                        Map.of("type", "image", "url", imgUrl1, "originalName", "frac_a1.png"),
                                        Map.of("type", "image", "url", imgUrl2, "originalName", "frac_b1.png")
                                )
                        )
                )
        );
        mockMvc.perform(put("/api/questions/" + qId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBodyFlagged)))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/questions/" + qId + "/approval")
                        .param("status", "APPROVED")
                        .header("Authorization", officerToken))
                .andExpect(status().isBadRequest());

        // 4. Mark option A verified (editing text while retaining image) -> approval succeeds!
        Map<String, Object> updateBodyVerified = Map.of(
                "subject", "Control Systems",
                "topic", "Bode Plot",
                "difficulty", "MEDIUM",
                "questionType", "MCQ",
                "questionText", "Identify the transfer function $G(s)$.",
                "marks", 2,
                "approvalStatus", "DRAFT",
                "options", List.of(
                        Map.of(
                                "optionLabel", "A",
                                "optionText", "G(s) = updated text after",
                                "needsReview", false,
                                "isCorrect", true,
                                "sortOrder", 0,
                                "contentBlocks", List.of(
                                        Map.of("type", "text", "text", "G(s) ="),
                                        Map.of("type", "image", "url", imgUrl1, "originalName", "frac_a1.png"),
                                        Map.of("type", "text", "text", "updated text after")
                                )
                        ),
                        Map.of(
                                "optionLabel", "B",
                                "optionText", "",
                                "isCorrect", false,
                                "sortOrder", 1,
                                "contentBlocks", List.of(
                                        Map.of("type", "image", "url", imgUrl2, "originalName", "frac_b1.png")
                                )
                        ),
                        Map.of(
                                "optionLabel", "C",
                                "optionText", "",
                                "isCorrect", false,
                                "sortOrder", 2,
                                "contentBlocks", List.of(
                                        Map.of("type", "image", "url", imgUrl1, "originalName", "frac_a1.png"),
                                        Map.of("type", "image", "url", imgUrl2, "originalName", "frac_b1.png")
                                )
                        )
                )
        );
        mockMvc.perform(put("/api/questions/" + qId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateBodyVerified)))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/questions/" + qId + "/approval")
                        .param("status", "APPROVED")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvalStatus").value("APPROVED"));

        // 5. Reload question and confirm exact block order & durable URLs survive persistence
        MvcResult getRes = mockMvc.perform(get("/api/questions/" + qId).header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode optsNode = objectMapper.readTree(getRes.getResponse().getContentAsString()).path("data").path("options");
        assertThat(optsNode.get(0).path("contentBlocks").size()).isEqualTo(3);
        assertThat(optsNode.get(0).path("contentBlocks").get(0).path("type").asText()).isEqualTo("text");
        assertThat(optsNode.get(0).path("contentBlocks").get(0).path("text").asText()).isEqualTo("G(s) =");
        assertThat(optsNode.get(0).path("contentBlocks").get(1).path("type").asText()).isEqualTo("image");
        assertThat(optsNode.get(0).path("contentBlocks").get(1).path("url").asText()).isEqualTo(imgUrl1);
        assertThat(optsNode.get(0).path("contentBlocks").get(2).path("type").asText()).isEqualTo("text");
        assertThat(optsNode.get(0).path("contentBlocks").get(2).path("text").asText()).isEqualTo("updated text after");
        assertThat(optsNode.get(1).path("contentBlocks").size()).isEqualTo(1);
        assertThat(optsNode.get(1).path("contentBlocks").get(0).path("type").asText()).isEqualTo("image");
        assertThat(optsNode.get(2).path("contentBlocks").size()).isEqualTo(2);

        // 6. Attach to an active exam, start as student, verify student receives mixed blocks & can fetch image bytes
        Examination exam = new Examination();
        exam.setExamCode("MIX-OPT-101");
        exam.setTitle("Mixed Option Test");
        exam.setDurationMinutes(30);
        exam.setTotalMarks(2);
        exam.setPassingMarks(1);
        exam.setStartTime(LocalDateTime.now().minusMinutes(5));
        exam.setEndTime(LocalDateTime.now().plusHours(1));
        exam.setStatus(ExamStatus.ACTIVE);
        exam.setRequireIdVerification(false);
        exam.setRequireCamera(false);
        exam.setRequireMicrophone(false);
        exam.setRequireScreenShare(false);
        exam.setReleaseResultsAutomatically(true);
        exam = examinationRepository.save(exam);

        ExamQuestion eq = new ExamQuestion();
        eq.setExamination(exam);
        Question qRef = new Question();
        qRef.setId(qId);
        eq.setQuestion(qRef);
        eq.setQuestionOrder(1);
        examQuestionRepository.save(eq);

        MvcResult startRes = mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", exam.getId(),
                                "studentId", student.getId(),
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode sessionData = objectMapper.readTree(startRes.getResponse().getContentAsString()).path("data");
        Long attemptId = sessionData.path("attemptId").asLong();
        JsonNode examOpts = sessionData.path("questions").get(0).path("options");
        assertThat(examOpts.get(0).path("contentBlocks").size()).isEqualTo(3);
        assertThat(examOpts.get(1).path("contentBlocks").get(0).path("type").asText()).isEqualTo("image");
        Long optAId = examOpts.get(0).path("id").asLong();

        // Student can fetch the protected option image bytes!
        mockMvc.perform(get(imgUrl1).header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));

        // 7. Submit answer and verify Review Answers returns exact mixed option content
        mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionId", qId,
                                "selectedOptionId", optAId
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/exam-attempts/" + attemptId + "/submit")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("studentId", student.getId()))))
                .andExpect(status().isOk());

        ExamResult result = examResultRepository.findByAttemptId(attemptId).orElseThrow();
        MvcResult reviewRes = mockMvc.perform(get("/api/results/" + result.getId() + "/review")
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.correctCount").value(1))
                .andReturn();
        // Officer attempt review endpoint must also return exact mixed option blocks + selected option + answerId
        mockMvc.perform(get("/api/results/attempt/" + attemptId + "/review")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalQuestions").value(1))
                .andExpect(jsonPath("$.data.correctCount").value(1))
                .andExpect(jsonPath("$.data.questions[0].answerId").isNumber())
                .andExpect(jsonPath("$.data.questions[0].options[0].selectedByStudent").value(true))
                .andExpect(jsonPath("$.data.questions[0].options[0].contentBlocks.length()").value(3))
                .andExpect(jsonPath("$.data.questions[0].options[1].contentBlocks[0].type").value("image"));
        JsonNode revOpts = objectMapper.readTree(reviewRes.getResponse().getContentAsString())
                .path("data").path("questions").get(0).path("options");
        assertThat(revOpts.get(0).path("contentBlocks").size()).isEqualTo(3);
        assertThat(revOpts.get(0).path("contentBlocks").get(1).path("url").asText()).isEqualTo(imgUrl1);
        assertThat(revOpts.get(1).path("contentBlocks").get(0).path("url").asText()).isEqualTo(imgUrl2);
    }
}
