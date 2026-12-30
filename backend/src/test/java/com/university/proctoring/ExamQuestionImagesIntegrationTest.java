package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.Student;
import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.repository.StudentRepository;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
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
class ExamQuestionImagesIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private byte[] makeTestImage(String format, Color color) throws Exception {
        BufferedImage img = new BufferedImage(120, 80,
                "png".equalsIgnoreCase(format) ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 120, 80);
        g.setColor(Color.WHITE);
        g.drawRect(10, 10, 100, 60);
        g.dispose();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(img, format, bos);
        return bos.toByteArray();
    }

    @Test
    void fullInlineExamQuestionAndImageWorkflowWorks() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String diyaToken = bearerFor("diya.nair@student.university.edu");
        String aaravToken = bearerFor("aarav.sharma@student.university.edu");

        Student diya = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();

        // 1. Add multiple questions directly (MCQ, CHECKBOXES, PARAGRAPH)
        MvcResult q1Res = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subject", "Electrical Engineering",
                                "topic", "Circuits",
                                "difficulty", "MEDIUM",
                                "questionType", "MCQ",
                                "questionText", "Find the equivalent resistance in the circuit diagram below.",
                                "marks", 4,
                                "options", List.of(
                                        Map.of("optionLabel", "A", "optionText", "5 Ohm", "isCorrect", true, "sortOrder", 0),
                                        Map.of("optionLabel", "B", "optionText", "10 Ohm", "isCorrect", false, "sortOrder", 1)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long q1Id = objectMapper.readTree(q1Res.getResponse().getContentAsString()).path("data").path("id").asLong();

        MvcResult q2Res = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subject", "Computer Science",
                                "topic", "Architecture",
                                "difficulty", "HARD",
                                "questionType", "CHECKBOXES",
                                "questionText", "Select all valid statements about the architecture flowchart.",
                                "marks", 4,
                                "options", List.of(
                                        Map.of("optionLabel", "A", "optionText", "Uses cache", "isCorrect", true, "sortOrder", 0),
                                        Map.of("optionLabel", "B", "optionText", "Uses load balancer", "isCorrect", true, "sortOrder", 1),
                                        Map.of("optionLabel", "C", "optionText", "Single point of failure", "isCorrect", false, "sortOrder", 2)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long q2Id = objectMapper.readTree(q2Res.getResponse().getContentAsString()).path("data").path("id").asLong();

        MvcResult q3Res = mockMvc.perform(post("/api/questions")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subject", "Mechanical Engineering",
                                "topic", "Drawings",
                                "difficulty", "EASY",
                                "questionType", "PARAGRAPH",
                                "questionText", "Briefly explain the tolerance symbol.",
                                "expectedAnswer", "Concentricity tolerance",
                                "marks", 2
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long q3Id = objectMapper.readTree(q3Res.getResponse().getContentAsString()).path("data").path("id").asLong();

        // 2. Upload different images for q1 (PNG) and q2 (JPEG); reject fake image
        byte[] pngBytes = makeTestImage("png", Color.BLUE);
        byte[] jpgBytes = makeTestImage("jpg", Color.RED);

        MockMultipartFile pngFile = new MockMultipartFile("file", "circuit.png", "image/png", pngBytes);
        MockMultipartFile jpgFile = new MockMultipartFile("file", "flowchart.jpg", "image/jpeg", jpgBytes);
        MockMultipartFile fakeFile = new MockMultipartFile("file", "fake.png", "image/png", "not-a-real-image".getBytes());
        MockMultipartFile txtFile = new MockMultipartFile("file", "notes.txt", "text/plain", "hello world".getBytes());

        mockMvc.perform(multipart("/api/questions/" + q1Id + "/image").file(fakeFile).header("Authorization", officerToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/api/questions/" + q1Id + "/image").file(txtFile).header("Authorization", officerToken))
                .andExpect(status().isBadRequest());

        mockMvc.perform(multipart("/api/questions/" + q1Id + "/image").file(pngFile).header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imageUrl").value(org.hamcrest.Matchers.startsWith("/api/questions/" + q1Id + "/image")))
                .andExpect(jsonPath("$.data.imageOriginalName").value("circuit.png"));

        mockMvc.perform(multipart("/api/questions/" + q2Id + "/image").file(jpgFile).header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imageUrl").value(org.hamcrest.Matchers.startsWith("/api/questions/" + q2Id + "/image")))
                .andExpect(jsonPath("$.data.imageOriginalName").value("flowchart.jpg"));

        // Attach temporary image to q3, then remove it
        MockMultipartFile tempImg = new MockMultipartFile("file", "temp.png", "image/png", makeTestImage("png", Color.GREEN));
        mockMvc.perform(multipart("/api/questions/" + q3Id + "/image").file(tempImg).header("Authorization", officerToken))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/questions/" + q3Id + "/image").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.imageUrl").isEmpty());

        // 3. Edit q1 text before publishing
        mockMvc.perform(put("/api/questions/" + q1Id)
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "subject", "Electrical Engineering",
                                "topic", "Circuits",
                                "difficulty", "MEDIUM",
                                "questionType", "MCQ",
                                "questionText", "Updated: Find R_eq across terminals A-B in the diagram.",
                                "marks", 4,
                                "options", List.of(
                                        Map.of("optionLabel", "A", "optionText", "5 Ohm", "isCorrect", true, "sortOrder", 0),
                                        Map.of("optionLabel", "B", "optionText", "10 Ohm", "isCorrect", false, "sortOrder", 1)
                                )
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questionText").value("Updated: Find R_eq across terminals A-B in the diagram."));

        // 4. Create exam as DRAFT with ordered questions [q2, q1, q3], eligible: only Diya
        LocalDateTime now = LocalDateTime.now();
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "IMG-TEST-2026"),
                                Map.entry("title", "Engineering Diagrams Assessment"),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 4),
                                Map.entry("startTime", now.minusMinutes(10).toString()),
                                Map.entry("endTime", now.plusHours(2).toString()),
                                Map.entry("status", "DRAFT"),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", false),
                                Map.entry("requireMicrophone", false),
                                Map.entry("requireScreenShare", false),
                                Map.entry("questionIds", List.of(q2Id, q1Id, q3Id)),
                                Map.entry("eligibilityFilterJson", "{\"gender\":\"Female\",\"minCgpa\":\"9.0\",\"pwd\":\"NON_PWD\"}")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        // Draft question image must be forbidden to students
        mockMvc.perform(get("/api/questions/" + q1Id + "/image").header("Authorization", diyaToken))
                .andExpect(status().isForbidden());

        // 5. Officer previews ordered questions via GET /api/examinations/{id}/questions
        mockMvc.perform(get("/api/examinations/" + examId + "/questions").header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].id").value(q2Id))
                .andExpect(jsonPath("$.data[0].questionOrder").value(1))
                .andExpect(jsonPath("$.data[1].id").value(q1Id))
                .andExpect(jsonPath("$.data[1].questionOrder").value(2))
                .andExpect(jsonPath("$.data[2].id").value(q3Id))
                .andExpect(jsonPath("$.data[2].imageUrl").isEmpty());

        // Publish and activate exam
        mockMvc.perform(post("/api/examinations/" + examId + "/publish?activateNow=true")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Ineligible student (Aarav) cannot view question image
        mockMvc.perform(get("/api/questions/" + q1Id + "/image").header("Authorization", aaravToken))
                .andExpect(status().isForbidden());

        // 6. Eligible student (Diya) starts exam and sees exact question-image associations without correct answers
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", diyaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", diya.getId(),
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andDo(res -> {
                    JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
                    Long attemptId = data.path("attemptId").asLong();
                    JsonNode qs = data.path("questions");
                    assertThat(qs.size()).isEqualTo(3);

                    // Student attempt receives the exact same 3 questions (order may be randomized per attempt)
                    // with intact image associations and without leaking correct answers.
                    java.util.Map<Long, JsonNode> byId = new java.util.HashMap<>();
                    for (JsonNode qNode : qs) {
                        byId.put(qNode.path("questionId").asLong(), qNode);
                    }
                    assertThat(byId.keySet()).containsExactlyInAnyOrder(q1Id, q2Id, q3Id);

                    JsonNode q2Node = byId.get(q2Id);
                    assertThat(q2Node.path("imageUrl").asText()).startsWith("/api/questions/" + q2Id + "/image");
                    assertThat(q2Node.path("options").get(0).has("isCorrect")).isFalse();

                    JsonNode q1Node = byId.get(q1Id);
                    assertThat(q1Node.path("imageUrl").asText()).startsWith("/api/questions/" + q1Id + "/image");
                    assertThat(q1Node.path("options").get(0).has("isCorrect")).isFalse();

                    JsonNode q3Node = byId.get(q3Id);
                    assertThat(q3Node.path("imageUrl").isNull()).isTrue();
                    assertThat(q3Node.has("expectedAnswer")).isFalse();

                    // Fetch both images as eligible student
                    mockMvc.perform(get("/api/questions/" + q1Id + "/image").header("Authorization", diyaToken))
                            .andExpect(status().isOk())
                            .andExpect(content().contentType(MediaType.IMAGE_PNG));
                    mockMvc.perform(get("/api/questions/" + q2Id + "/image").header("Authorization", diyaToken))
                            .andExpect(status().isOk())
                            .andExpect(content().contentType(MediaType.IMAGE_JPEG));

                    // Save answer for q1 and submit exam
                    Long q1OptA = q1Node.path("options").get(0).path("id").asLong();
                    mockMvc.perform(put("/api/exam-attempts/" + attemptId + "/answer")
                                    .header("Authorization", diyaToken)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(objectMapper.writeValueAsString(Map.of(
                                            "questionId", q1Id,
                                            "selectedOptionId", q1OptA
                                    ))))
                            .andExpect(status().isOk());

                    // 7. Student submits exam successfully
                    mockMvc.perform(post("/api/exam-attempts/" + attemptId + "/submit?autoSubmit=false")
                                    .header("Authorization", diyaToken))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.data.obtainedMarks").value(4))
                            .andExpect(jsonPath("$.data.totalMarks").value(10));
                });
    }
}
