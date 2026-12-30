package com.university.proctoring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.entity.*;
import com.university.proctoring.entity.enums.*;
import com.university.proctoring.integration.AiEngineClient;
import com.university.proctoring.repository.*;
import com.university.proctoring.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
@TestPropertySource(properties = {
        "app.proctoring.require-face-verification=true",
        "app.proctoring.face-similarity-threshold=0.50",
        "app.proctoring.max-face-verification-attempts=0"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PhotoFormatsAndFaceVerificationFlowTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private UserAccountRepository userAccountRepository;
    @Autowired private StudentRepository studentRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private PreExamCheckStateRepository preExamCheckStateRepository;

    @MockBean private AiEngineClient aiEngineClient;

    private String bearerFor(String email) {
        UserAccount acc = userAccountRepository.findByEmailIgnoreCase(email).orElseThrow();
        return "Bearer " + jwtService.generateAccessToken(acc.getId(), acc.getEmail(), acc.getRole());
    }

    private byte[] encodeImage(String format, Color color) throws Exception {
        BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, 32, 32);
        g.dispose();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(img, format, bos);
        return bos.toByteArray();
    }

    private byte[] makeMinimalWebpBytes() {
        return new byte[]{
                'R', 'I', 'F', 'F', 20, 0, 0, 0,
                'W', 'E', 'B', 'P', 'V', 'P', '8', ' ',
                8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0
        };
    }

    private String unlockMasterSheet(String officerToken) throws Exception {
        MvcResult unlockRes = mockMvc.perform(post("/api/master-sheets/unlock")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"Officer@123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode d = objectMapper.readTree(unlockRes.getResponse().getContentAsString()).path("data");
        String tok = d.path("masterSheetAccessToken").asText();
        return (tok != null && !tok.isBlank()) ? tok : d.path("accessToken").asText();
    }

    @Test
    void supportsMixedImageFormatsStripsRepeatedExtensionsAndReportsHeicUnsupported() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        String unlockToken = unlockMasterSheet(officerToken);

        MvcResult statusRes = mockMvc.perform(get("/api/student-photos/status")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode students = objectMapper.readTree(statusRes.getResponse().getContentAsString()).path("data").path("students");
        assertThat(students.size()).isGreaterThanOrEqualTo(4);
        String c1 = students.get(0).path("studentCode").asText();
        String c2 = students.get(1).path("studentCode").asText();
        String c3 = students.get(2).path("studentCode").asText();
        String c4 = students.get(3).path("studentCode").asText();

        byte[] jpg = encodeImage("jpg", Color.BLUE);
        byte[] png = encodeImage("png", Color.GREEN);
        byte[] gif = encodeImage("gif", Color.RED);
        byte[] bmp = encodeImage("bmp", Color.YELLOW);
        byte[] webp = makeMinimalWebpBytes();
        byte[] fake = "not-really-an-image".getBytes(StandardCharsets.UTF_8);

        MvcResult res = mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(new MockMultipartFile("files", "folder/" + c1 + ".jpg.jpeg", "image/jpeg", jpg))
                        .file(new MockMultipartFile("files", "folder/  " + c2 + ".jpg.jpg.png", "image/png", png))
                        .file(new MockMultipartFile("files", "folder/" + c3 + ".GIF", "image/gif", gif))
                        .file(new MockMultipartFile("files", "folder/" + c4 + ".BMP", "image/bmp", bmp))
                        .file(new MockMultipartFile("files", "folder/999999.webp", "image/webp", webp))
                        .file(new MockMultipartFile("files", "folder/" + c1 + ".heic", "image/heic", fake))
                        .file(new MockMultipartFile("files", "folder/disguised.gif", "image/gif", fake))
                        .param("overwrite", "false")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andReturn();

        // Test 1b: Disguised non-image content using a REAL Master Sheet roll number must fail as INVALID
        MvcResult fakeRes = mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(new MockMultipartFile("files", "folder/" + c1 + ".gif", "image/gif", fake))
                        .param("overwrite", "true")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(fakeRes.getResponse().getContentAsString())
                .path("data").path("invalidCount").asInt()).isEqualTo(1);
        assertThat(objectMapper.readTree(fakeRes.getResponse().getContentAsString())
                .path("data").path("replacedCount").asInt()).isEqualTo(0);

        JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
        assertThat(data.path("uploadedCount").asInt()).isEqualTo(4);
        assertThat(data.path("unmatchedCount").asInt()).isEqualTo(2); // 999999.webp + disguised.gif (not in Master Sheet)
        assertThat(data.path("invalidCount").asInt()).isEqualTo(1);   // .heic UNSUPPORTED

        // Ensure .heic is explicitly reported as UNSUPPORTED with extracted roll number c1
        boolean sawHeicUnsupported = false;
        for (JsonNode r : data.path("results")) {
            if (r.path("filename").asText().endsWith(".heic")) {
                assertThat(r.path("status").asText()).isEqualTo("UNSUPPORTED");
                assertThat(r.path("studentCode").asText()).isEqualTo(c1);
                sawHeicUnsupported = true;
            }
        }
        assertThat(sawHeicUnsupported).isTrue();
    }

    @Test
    void enforcesReadinessSequenceAndAllowsUnlimitedFaceCapturesUntil60PercentMatch() throws Exception {
        String officerToken = bearerFor("tap@nitandhra.ac.in");
        Student student = studentRepository.findByStudentCode("UNI2026CS002").orElseThrow();
        String studentToken = bearerFor(student.getEmail());
        Question anyQ = questionRepository.findAll().get(0);

        // Upload official photo for student
        String unlockToken = unlockMasterSheet(officerToken);

        byte[] png = encodeImage("png", Color.CYAN);
        MvcResult upRes = mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(new MockMultipartFile("files", student.getStudentCode() + ".png", "image/png", png))
                        .param("overwrite", "true")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode upData = objectMapper.readTree(upRes.getResponse().getContentAsString()).path("data");
        assertThat(upData.path("uploadedCount").asInt() + upData.path("replacedCount").asInt()).isEqualTo(1);

        // Create & publish active exam requiring camera, mic, screen share, instructions, and face verification
        MvcResult examRes = mockMvc.perform(post("/api/examinations")
                        .header("Authorization", officerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("examCode", "SEQ-FACE-60"),
                                Map.entry("title", "Readiness Sequence & Face 60 Test"),
                                Map.entry("instructions", "Read carefully before starting."),
                                Map.entry("durationMinutes", 30),
                                Map.entry("totalMarks", 10),
                                Map.entry("passingMarks", 4),
                                Map.entry("startTime", LocalDateTime.now().minusMinutes(5).withNano(0).toString()),
                                Map.entry("endTime", LocalDateTime.now().plusHours(1).withNano(0).toString()),
                                Map.entry("requireIdVerification", false),
                                Map.entry("requireCamera", true),
                                Map.entry("requireMicrophone", true),
                                Map.entry("requireScreenShare", true),
                                Map.entry("questionIds", List.of(anyQ.getId())),
                                Map.entry("eligibleStudentIds", List.of(student.getId()))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        Long examId = objectMapper.readTree(examRes.getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(post("/api/examinations/" + examId + "/publish?activateNow=true")
                        .header("Authorization", officerToken))
                .andExpect(status().isOk());

        // Complete camera & mic checks (screen share NOT yet done!)
        mockMvc.perform(post("/api/proctoring/pre-exam/camera-check")
                        .param("examinationId", String.valueOf(examId))
                        .param("passed", "true")
                        .header("Authorization", studentToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/proctoring/pre-exam/mic-check")
                        .param("examinationId", String.valueOf(examId))
                        .param("passed", "true")
                        .header("Authorization", studentToken))
                .andExpect(status().isOk());

        // Sequence check 1: Cannot verify face BEFORE screen sharing and instruction agreement
        mockMvc.perform(multipart("/api/face-verification/verify")
                        .file(new MockMultipartFile("file", "live.png", "image/png", png))
                        .param("examinationId", String.valueOf(examId))
                        .header("Authorization", studentToken))
                .andExpect(status().isBadRequest());

        // Step 1 (current intended workflow): Student reviews & agrees to instructions BEFORE screen share
        mockMvc.perform(post("/api/proctoring/pre-exam/instructions/agree")
                        .param("examinationId", String.valueOf(examId))
                        .header("Authorization", studentToken))
                .andExpect(status().isOk());

        // Sequence check 2: Cannot verify face while screen sharing is still inactive
        mockMvc.perform(multipart("/api/face-verification/verify")
                        .file(new MockMultipartFile("file", "live.png", "image/png", png))
                        .param("examinationId", String.valueOf(examId))
                        .header("Authorization", studentToken))
                .andExpect(status().isBadRequest());

        // Activate screen share
        mockMvc.perform(post("/api/proctoring/screen-share/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "displaySurface", "monitor"
                        ))))
                .andExpect(status().isOk());

        // Sequence check 3: Cannot start exam BEFORE face verification succeeds
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", student.getId(),
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isForbidden());

        // Simulate unsafe non-embedding heuristic returning matched=true -> MUST BE REJECTED by backend!
        when(aiEngineClient.verifyFaceIdentity(any(), anyString(), any(), anyString()))
                .thenReturn(Map.of(
                        "matched", true,
                        "status", "VERIFIED",
                        "similarityScore", 0.79,
                        "thresholdUsed", 0.50,
                        "engine", "OPENCV_MULTI_DESCRIPTOR",
                        "faceCountLive", 1,
                        "message", "Unsafe heuristic"
                ));
        mockMvc.perform(multipart("/api/face-verification/verify")
                        .file(new MockMultipartFile("file", "live_heuristic.png", "image/png", png))
                        .param("examinationId", String.valueOf(examId))
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verified").value(false))
                .andExpect(jsonPath("$.data.status").value("ENGINE_UNAVAILABLE"));

        // Simulate 7 consecutive failed SFace matches (0.29 like real impostor!) -> NEVER locks out!
        when(aiEngineClient.verifyFaceIdentity(any(), anyString(), any(), anyString()))
                .thenReturn(Map.of(
                        "matched", false,
                        "status", "FAILED",
                        "similarityScore", 0.29,
                        "thresholdUsed", 0.50,
                        "engine", "OPENCV_SFACE_ONNX",
                        "faceCountLive", 1,
                        "message", "Below threshold"
                ));
        for (int attempt = 2; attempt <= 8; attempt++) {
            mockMvc.perform(multipart("/api/face-verification/verify")
                            .file(new MockMultipartFile("file", "live_" + attempt + ".png", "image/png", png))
                            .param("examinationId", String.valueOf(examId))
                            .header("Authorization", studentToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.verified").value(false))
                    .andExpect(jsonPath("$.data.unlimitedAttempts").value(true))
                    .andExpect(jsonPath("$.data.requiresOfficerReview").value(false))
                    .andExpect(jsonPath("$.data.attemptsUsed").value(attempt));
        }

        // 9th capture using real SFace embedding scores 0.94 (>= 0.50) -> IMMEDIATELY verifies!
        when(aiEngineClient.verifyFaceIdentity(any(), anyString(), any(), anyString()))
                .thenReturn(Map.of(
                        "matched", true,
                        "status", "VERIFIED",
                        "similarityScore", 0.94,
                        "thresholdUsed", 0.50,
                        "engine", "OPENCV_SFACE_ONNX",
                        "faceCountLive", 1,
                        "message", "Identity Verified Successfully"
                ));
        mockMvc.perform(multipart("/api/face-verification/verify")
                        .file(new MockMultipartFile("file", "live_9.png", "image/png", png))
                        .param("examinationId", String.valueOf(examId))
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verified").value(true))
                .andExpect(jsonPath("$.data.status").value("VERIFIED"))
                .andExpect(jsonPath("$.data.message").value("Identity Verified Successfully"));

        // Officer replaces student's reference photo -> old verification hash no longer authorizes exam start!
        byte[] replacedPng = encodeImage("png", Color.MAGENTA);
        mockMvc.perform(multipart("/api/student-photos/bulk-upload")
                        .file(new MockMultipartFile("files", student.getStudentCode() + ".png", "image/png", replacedPng))
                        .param("overwrite", "true")
                        .header("Authorization", officerToken)
                        .header("X-Master-Sheet-Token", unlockToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.replacedCount").value(1));

        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", student.getId(),
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isForbidden());

        // Fresh match against the newly replaced reference photo succeeds -> now exam start succeeds!
        mockMvc.perform(multipart("/api/face-verification/verify")
                        .file(new MockMultipartFile("file", "live_fresh.png", "image/png", replacedPng))
                        .param("examinationId", String.valueOf(examId))
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verified").value(true))
                .andExpect(jsonPath("$.data.status").value("VERIFIED"));

        // Now starting the examination succeeds immediately!
        mockMvc.perform(post("/api/exam-attempts/start")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "examinationId", examId,
                                "studentId", student.getId(),
                                "cameraActive", true,
                                "microphoneActive", true,
                                "screenShareActive", true,
                                "instructionsAgreed", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attemptId").isNumber());
    }
}
