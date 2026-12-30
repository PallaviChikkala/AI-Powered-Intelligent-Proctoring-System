package com.university.proctoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Question;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.entity.enums.ApprovalStatus;
import com.university.proctoring.entity.enums.DifficultyLevel;
import com.university.proctoring.entity.enums.QuestionSourceType;
import com.university.proctoring.entity.enums.QuestionType;
import com.university.proctoring.repository.QuestionRepository;
import com.university.proctoring.repository.UserAccountRepository;
import com.university.proctoring.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AiApprovalAndPublishIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private QuestionRepository questionRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    @Test
    void approveAllRejectsInvalidAndBlocksPublishingUnapprovedOrModifyingPublishedExams() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");

        // 1. AI health endpoint returns structured response (never 500 even if FastAPI is offline in unit test)
        mockMvc.perform(get("/api/study-materials/ai-health").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.up").exists());

        // 2. Create a valid draft AI question
        MvcResult validRes = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subject", "Electrical Engineering",
                                "topic", "Circuits",
                                "difficulty", "MEDIUM",
                                "questionType", "MCQ",
                                "sourceType", "AI_GENERATED",
                                "approvalStatus", "DRAFT",
                                "questionText", "Calculate equivalent resistance across terminals A-B for 10 Ω and 20 Ω.",
                                "marks", 2,
                                "options", List.of(
                                        Map.of("optionLabel", "A", "optionText", "30 Ω", "isCorrect", true, "sortOrder", 0),
                                        Map.of("optionLabel", "B", "optionText", "10 Ω", "isCorrect", false, "sortOrder", 1)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long validQId = objectMapper.readTree(validRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        // 3. Persist an INVALID draft question directly (MCQ with 0 options)
        Question invalidQ = new Question();
        invalidQ.setSubject("Electrical Engineering");
        invalidQ.setTopic("Invalid");
        invalidQ.setDifficulty(DifficultyLevel.EASY);
        invalidQ.setQuestionType(QuestionType.MCQ);
        invalidQ.setSourceType(QuestionSourceType.AI_GENERATED);
        invalidQ.setApprovalStatus(ApprovalStatus.DRAFT);
        invalidQ.setQuestionText("Incomplete objective question without options");
        invalidQ.setMarks(2);
        invalidQ = questionRepository.save(invalidQ);

        // Individual approve of invalid question must fail with 400
        mockMvc.perform(patch("/api/questions/" + invalidQ.getId() + "/approval?status=APPROVED")
                        .header("Authorization", officerToken))
                .andExpect(status().isBadRequest());

        // 4. Bulk approve-all approves ONLY the valid question and skips the invalid one
        mockMvc.perform(post("/api/questions/approve-all")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "questionIds", List.of(validQId, invalidQ.getId())
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvedCount").value(1))
                .andExpect(jsonPath("$.data.invalidCount").value(1));

        // Re-running approve-all does not duplicate-approve
        mockMvc.perform(post("/api/questions/approve-all")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("questionIds", List.of(validQId)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvedCount").value(0))
                .andExpect(jsonPath("$.data.skippedAlreadyApprovedCount").value(1));

        // 5. Draft exam containing unapproved/invalid question CANNOT be published
        LocalDateTime now = LocalDateTime.now();
        MvcResult blockedExamRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "PUB-BLOCK-01"),
                                Map.entry("title", "Blocked Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.plusMinutes(20).toString()),
                                Map.entry("endTime", now.plusMinutes(80).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("questionIds", List.of(validQId, invalidQ.getId())),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long blockedExamId = objectMapper.readTree(blockedExamRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + blockedExamId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isBadRequest());

        // 6. Draft exam with ONLY approved valid question publishes cleanly and is LOCKED against edits
        MvcResult goodExamRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "PUB-GOOD-01"),
                                Map.entry("title", "Approved Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.plusMinutes(20).toString()),
                                Map.entry("endTime", now.plusMinutes(80).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("questionIds", List.of(validQId)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long goodExamId = objectMapper.readTree(goodExamRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + goodExamId + "/publish").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SCHEDULED"));

        // Create and publish an exam whose window has already started -> becomes ACTIVE immediately
        MvcResult activeExamRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "PUB-ACT-LOCK-01"),
                                Map.entry("title", "Active Locked Exam"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.minusMinutes(1).toString()),
                                Map.entry("endTime", now.plusMinutes(80).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("questionIds", List.of(validQId)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long activeExamId = objectMapper.readTree(activeExamRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/examinations/" + activeExamId + "/publish")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Modifying locked structural fields on an ACTIVE exam must be blocked (400)
        mockMvc.perform(put("/api/examinations/" + activeExamId)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "PUB-ACT-LOCK-01"),
                                Map.entry("title", "Tampered Title"),
                                Map.entry("durationMinutes", 60),
                                Map.entry("totalMarks", 2),
                                Map.entry("passingMarks", 1),
                                Map.entry("startTime", now.minusMinutes(1).toString()),
                                Map.entry("endTime", now.plusMinutes(80).toString()),
                                Map.entry("status", "ACTIVE"),
                                Map.entry("questionIds", List.of(validQId))
                        ))))
                .andExpect(status().isBadRequest());
    }
}
