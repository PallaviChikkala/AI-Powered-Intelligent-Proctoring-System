package com.university.proctoring.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.university.proctoring.exception.BadRequestException;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Outbound HTTP adapter to the Python FastAPI Deep Learning / AI microservice.
 */
@Component
public class AiEngineClient {

    private static final Logger log = LoggerFactory.getLogger(AiEngineClient.class);

    @Value("${app.ai.base-url:http://127.0.0.1:8000}")
    private String aiBaseUrl;

    @Value("${app.ai.api-key:}")
    private String aiApiKey;

    @Value("${app.ai.connect-timeout-ms:5000}")
    private int connectTimeoutMs;

    @Value("${app.ai.read-timeout-ms:45000}")
    private int readTimeoutMs;

    @Value("${app.ai.generation-read-timeout-ms:90000}")
    private int generationReadTimeoutMs;

    private RestTemplate restTemplate;
    private RestTemplate healthRestTemplate;
    private RestTemplate monitoringRestTemplate;
    private RestTemplate generationRestTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AiEngineClient() {
        initRestTemplates(5000, 45000, 90000);
    }

    @PostConstruct
    void applyConfiguredTimeouts() {
        initRestTemplates(connectTimeoutMs, readTimeoutMs, generationReadTimeoutMs);
    }

    private void initRestTemplates(int connMs, int readMs, int genReadMs) {
        // Persistent HTTP/1.1 keep-alive connection pool via JDK 21 HttpClient (eliminates TCP TIME_WAIT exhaustion under 500+ concurrent students)
        HttpClient pooledClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(Math.max(1000, connMs)))
                .build();

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(pooledClient);
        factory.setReadTimeout(Duration.ofMillis(Math.max(5000, readMs)));
        this.restTemplate = new RestTemplate(factory);

        HttpClient healthClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(Math.min(3000, Math.max(1000, connMs))))
                .build();
        JdkClientHttpRequestFactory healthFactory = new JdkClientHttpRequestFactory(healthClient);
        healthFactory.setReadTimeout(Duration.ofMillis(6000));
        this.healthRestTemplate = new RestTemplate(healthFactory);

        // Resilient timeout for live monitoring frames using shared keep-alive pool
        JdkClientHttpRequestFactory monFactory = new JdkClientHttpRequestFactory(pooledClient);
        monFactory.setReadTimeout(Duration.ofMillis(15000));
        this.monitoringRestTemplate = new RestTemplate(monFactory);

        JdkClientHttpRequestFactory genFactory = new JdkClientHttpRequestFactory(pooledClient);
        genFactory.setReadTimeout(Duration.ofMillis(Math.max(10000, genReadMs)));
        this.generationRestTemplate = new RestTemplate(genFactory);
    }

    private String endpoint(String path) {
        String base = (aiBaseUrl == null ? "" : aiBaseUrl.trim()).replaceAll("/+$", "");
        String cleanPath = path.startsWith("/") ? path : "/" + path;
        return base + cleanPath;
    }

    private String unreachableMessage(String operation, Exception ex) {
        String base = (aiBaseUrl == null ? "" : aiBaseUrl.trim()).replaceAll("/+$", "");
        String detail = ex.getMessage() != null ? ex.getMessage() : "Connection refused";
        return operation + " is unavailable because the AI microservice at " + base
                + " could not be reached (" + detail
                + "). Start the FastAPI AI service (e.g. start_all.ps1 or uvicorn AI.api:app) and try again.";
    }

    public String getAiBaseUrl() {
        return aiBaseUrl != null ? aiBaseUrl.trim().replaceAll("/+$", "") : "";
    }

    public Map<String, Object> checkHealth() {
        if (!isConfigured()) {
            return Map.of("up", false, "error", "AI_ENGINE_BASE_URL is not configured");
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                ResponseEntity<Map<String, Object>> res = healthRestTemplate.exchange(
                        endpoint("/health"),
                        HttpMethod.GET,
                        null,
                        new ParameterizedTypeReference<>() {}
                );
                Map<String, Object> body = res.getBody() != null ? new HashMap<>(res.getBody()) : new HashMap<>();
                String reportedStatus = body.get("status") != null ? String.valueOf(body.get("status")) : "";
                boolean up = res.getStatusCode().is2xxSuccessful()
                        && (reportedStatus.isBlank() || "UP".equalsIgnoreCase(reportedStatus));
                body.put("up", up);
                body.put("status", up ? "UP" : "DOWN");
                body.put("url", getAiBaseUrl());
                return body;
            } catch (Exception ex) {
                boolean isTimeout = ex instanceof ResourceAccessException
                        && ex.getCause() instanceof java.net.SocketTimeoutException;
                if (attempt == 0 && isTimeout) {
                    try { Thread.sleep(250); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                    continue;
                }
                return Map.of(
                        "up", false,
                        "url", getAiBaseUrl(),
                        "error", ex.getMessage() != null ? ex.getMessage() : "Connection refused"
                );
            }
        }
        return Map.of("up", false, "url", getAiBaseUrl(), "error", "Health check failed");
    }

    public boolean isConfigured() {
        return aiBaseUrl != null && !aiBaseUrl.isBlank();
    }

    public boolean dispatchQuestionGenerationJob(
            Long studyMaterialId,
            String sourceType,
            String fileUrl,
            String subject,
            int quantity,
            String difficulty
    ) {
        if (!isConfigured()) {
            log.info("AI Engine base URL not configured. StudyMaterial {} queued in integration staging mode.", studyMaterialId);
            return false;
        }
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("studyMaterialId", studyMaterialId);
            payload.put("sourceType", sourceType);
            payload.put("fileUrl", fileUrl);
            payload.put("subject", subject);
            payload.put("quantity", quantity);
            payload.put("difficulty", difficulty);

            HttpHeaders headers = buildHeaders(MediaType.APPLICATION_JSON);
            restTemplate.postForEntity(aiBaseUrl + "/v1/questions/generate", new HttpEntity<>(payload, headers), String.class);
            return true;
        } catch (Exception ex) {
            log.warn("Failed to reach external AI Engine for StudyMaterial {}: {}", studyMaterialId, ex.getMessage());
            return false;
        }
    }

    public Map<String, Object> previewCoveragePlan(
            List<MultipartFile> files,
            int quantity,
            String difficulty
    ) {
        if (!isConfigured()) {
            throw new BadRequestException("AI microservice URL (AI_ENGINE_BASE_URL) is not configured.");
        }
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            for (MultipartFile f : files) {
                byte[] bytes = f.getBytes();
                String filename = f.getOriginalFilename() != null ? f.getOriginalFilename() : "document.txt";
                body.add("files", new ByteArrayResource(bytes) {
                    @Override
                    public String getFilename() {
                        return filename;
                    }
                });
            }
            body.add("quantity", String.valueOf(quantity));
            body.add("difficulty", difficulty != null ? difficulty : "MIXED");

            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<Map<String, Object>> response = generationRestTemplate.exchange(
                    endpoint("/v1/questions/coverage-plan"),
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    new ParameterizedTypeReference<>() {}
            );
            return response.getBody();
        } catch (HttpStatusCodeException ex) {
            throw new BadRequestException(extractFastApiDetail(ex.getResponseBodyAsString(), "Unable to build document coverage plan"));
        } catch (ResourceAccessException ex) {
            throw new BadRequestException(unreachableMessage("Document coverage plan", ex));
        } catch (Exception ex) {
            throw new BadRequestException("Document coverage plan error: " + ex.getMessage());
        }
    }

    public Map<String, Object> generateQuestionsSync(
            List<MultipartFile> files,
            String subject,
            int quantity,
            String difficulty,
            String questionTypes,
            int marksPerQuestion,
            String topics
    ) {
        return generateQuestionsSync(files, subject, quantity, difficulty, questionTypes, marksPerQuestion, topics, null);
    }

    public Map<String, Object> generateQuestionsSync(
            List<MultipartFile> files,
            String subject,
            int quantity,
            String difficulty,
            String questionTypes,
            int marksPerQuestion,
            String topics,
            String requestId
    ) {
        if (!isConfigured()) {
            throw new BadRequestException("AI microservice URL (AI_ENGINE_BASE_URL) is not configured.");
        }
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            for (MultipartFile f : files) {
                byte[] bytes = f.getBytes();
                String filename = f.getOriginalFilename() != null ? f.getOriginalFilename() : "document.txt";
                body.add("files", new ByteArrayResource(bytes) {
                    @Override
                    public String getFilename() {
                        return filename;
                    }
                });
            }
            body.add("subject", subject);
            body.add("quantity", String.valueOf(quantity));
            body.add("difficulty", difficulty);
            body.add("marksPerQuestion", String.valueOf(marksPerQuestion));
            if (questionTypes != null && !questionTypes.isBlank()) {
                body.add("questionTypes", questionTypes);
            }
            if (topics != null && !topics.isBlank()) {
                body.add("topics", topics);
            }
            if (requestId != null && !requestId.isBlank()) {
                body.add("requestId", requestId);
            }

            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            if (requestId != null && !requestId.isBlank()) {
                headers.set("X-Request-Id", requestId);
            }
            ResponseEntity<Map<String, Object>> response = generationRestTemplate.exchange(
                    endpoint("/v1/questions/generate-sync"),
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    new ParameterizedTypeReference<>() {}
            );
            return response.getBody();
        } catch (HttpStatusCodeException ex) {
            throw new BadRequestException(extractFastApiDetail(ex.getResponseBodyAsString(), "AI question generation failed"));
        } catch (ResourceAccessException ex) {
            throw new BadRequestException(unreachableMessage("AI question generation", ex));
        } catch (Exception ex) {
            throw new BadRequestException("AI question generation service error: " + ex.getMessage());
        }
    }

    public Map<String, Object> regenerateSingleQuestion(
            String sourceText,
            String subject,
            String topic,
            String difficulty,
            String questionType,
            int marks,
            List<String> excludeQuestions
    ) {
        if (!isConfigured()) {
            throw new BadRequestException("AI microservice URL (AI_ENGINE_BASE_URL) is not configured.");
        }
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("sourceText", sourceText);
            payload.put("subject", subject);
            payload.put("topic", topic);
            payload.put("difficulty", difficulty);
            payload.put("questionType", questionType);
            payload.put("marks", marks);
            payload.put("excludeQuestions", excludeQuestions);

            HttpHeaders headers = buildHeaders(MediaType.APPLICATION_JSON);
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                    endpoint("/v1/questions/regenerate-one"),
                    HttpMethod.POST,
                    new HttpEntity<>(payload, headers),
                    new ParameterizedTypeReference<>() {}
            );
            return response.getBody();
        } catch (HttpStatusCodeException ex) {
            throw new BadRequestException(extractFastApiDetail(ex.getResponseBodyAsString(), "AI question regeneration failed"));
        } catch (ResourceAccessException ex) {
            throw new BadRequestException(unreachableMessage("AI question regeneration", ex));
        } catch (Exception ex) {
            throw new BadRequestException("AI question regeneration error: " + ex.getMessage());
        }
    }

    public Map<String, Object> generateQuestionDiagram(
            String questionText,
            String subject,
            String topic,
            boolean force
    ) {
        if (!isConfigured()) {
            throw new BadRequestException("AI microservice URL (AI_ENGINE_BASE_URL) is not configured.");
        }
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("questionText", questionText);
            payload.put("subject", subject != null ? subject : "");
            payload.put("topic", topic != null ? topic : "");
            payload.put("force", force);

            HttpHeaders headers = buildHeaders(MediaType.APPLICATION_JSON);
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                    endpoint("/v1/questions/generate-diagram"),
                    HttpMethod.POST,
                    new HttpEntity<>(payload, headers),
                    new ParameterizedTypeReference<>() {}
            );
            return response.getBody();
        } catch (HttpStatusCodeException ex) {
            throw new BadRequestException(extractFastApiDetail(ex.getResponseBodyAsString(), "AI diagram generation failed"));
        } catch (ResourceAccessException ex) {
            throw new BadRequestException(unreachableMessage("AI diagram generation", ex));
        } catch (Exception ex) {
            throw new BadRequestException("AI diagram generation error: " + ex.getMessage());
        }
    }

    public Map<String, Object> extractQuestionsFromPdf(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Uploaded PDF file is empty.");
        }
        try {
            return extractQuestionsFromPdfBytes(file.getBytes(), file.getOriginalFilename());
        } catch (BadRequestException bre) {
            throw bre;
        } catch (Exception ex) {
            throw new BadRequestException("Unable to read uploaded PDF bytes: " + ex.getMessage());
        }
    }

    public Map<String, Object> extractQuestionsFromPdfBytes(byte[] pdfBytes, String originalFilename) {
        return extractQuestionsFromDocumentBytes(pdfBytes, originalFilename, null, null, null);
    }

    public Map<String, Object> extractQuestionsFromDocumentBytes(
            byte[] fileBytes,
            String originalFilename,
            Integer startQuestion,
            Integer endQuestion,
            String individualNumbers
    ) {
        if (!isConfigured()) {
            throw new BadRequestException("AI microservice URL (AI_ENGINE_BASE_URL) is not configured.");
        }
        Map<String, Object> health = checkHealth();
        if (!Boolean.TRUE.equals(health.get("up"))) {
            String reason = health.get("error") != null ? String.valueOf(health.get("error")) : "Connection refused";
            throw new BadRequestException(
                    "Question extraction is unavailable because the AI microservice at " + getAiBaseUrl()
                            + " is not reachable (" + reason + "). Start FastAPI using .\\start_all.ps1 and try again."
            );
        }
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            String filename = (originalFilename != null && !originalFilename.isBlank()) ? originalFilename : "question_paper.pdf";
            body.add("file", new ByteArrayResource(fileBytes) {
                @Override
                public String getFilename() {
                    return filename;
                }
            });
            if (startQuestion != null) body.add("startQuestion", String.valueOf(startQuestion));
            if (endQuestion != null) body.add("endQuestion", String.valueOf(endQuestion));
            if (individualNumbers != null && !individualNumbers.isBlank()) {
                body.add("individualNumbers", individualNumbers.trim());
            }

            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<Map<String, Object>> response = generationRestTemplate.exchange(
                    endpoint("/v1/questions/extract-document"),
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    new ParameterizedTypeReference<>() {}
            );
            return response.getBody();
        } catch (HttpStatusCodeException ex) {
            int code = ex.getStatusCode().value();
            if (code == 404) {
                throw new BadRequestException(
                        "FastAPI endpoint /v1/questions/extract-document returned 404 Not Found. Restart FastAPI from the latest repository code (start_all.ps1)."
                );
            }
            throw new BadRequestException(extractFastApiDetail(ex.getResponseBodyAsString(), "Question extraction failed (HTTP " + code + ")"));
        } catch (ResourceAccessException ex) {
            throw new BadRequestException(unreachableMessage("Question extraction", ex));
        } catch (Exception ex) {
            throw new BadRequestException("Question extraction error: " + ex.getMessage());
        }
    }

    public byte[] renderPdfPagePng(byte[] pdfBytes, String filename, int pageNumber, int dpi) {
        if (!isConfigured()) {
            throw new BadRequestException("AI microservice URL (AI_ENGINE_BASE_URL) is not configured.");
        }
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            String safeName = filename != null && !filename.isBlank() ? filename : "question_paper.pdf";
            body.add("file", new ByteArrayResource(pdfBytes) {
                @Override
                public String getFilename() {
                    return safeName;
                }
            });
            body.add("pageNumber", String.valueOf(pageNumber));
            body.add("dpi", String.valueOf(dpi));

            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<byte[]> response = restTemplate.exchange(
                    endpoint("/v1/questions/render-pdf-page"),
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    byte[].class
            );
            return response.getBody();
        } catch (HttpStatusCodeException ex) {
            throw new BadRequestException(extractFastApiDetail(ex.getResponseBodyAsString(), "Unable to render PDF page"));
        } catch (ResourceAccessException ex) {
            throw new BadRequestException(unreachableMessage("PDF page preview", ex));
        } catch (Exception ex) {
            throw new BadRequestException("PDF page preview error: " + ex.getMessage());
        }
    }

    public Map<String, Object> analyzeIdCardSync(byte[] imageBytes, String filename, String studentCode, String studentName) {
        if (!isConfigured()) {
            return null;
        }
        long startMs = System.currentTimeMillis();
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new ByteArrayResource(imageBytes) {
                @Override
                public String getFilename() {
                    return filename != null ? filename : "id_card.jpg";
                }
            });
            body.add("studentCode", studentCode);
            if (studentName != null) {
                body.add("studentName", studentName);
            }
            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<Map<String, Object>> res = restTemplate.exchange(
                    aiBaseUrl + "/v1/id-verification/analyze-upload",
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    new ParameterizedTypeReference<>() {}
            );
            long elapsed = System.currentTimeMillis() - startMs;
            log.info("ID card OCR completed in {} ms (student={}, bytes={})", elapsed, studentCode, imageBytes.length);
            return res.getBody();
        } catch (Exception ex) {
            long elapsed = System.currentTimeMillis() - startMs;
            log.warn("Synchronous ID card OCR failed after {} ms (student={}): {}", elapsed, studentCode, ex.getMessage());
            return Map.of(
                    "recommendedStatus", "RETRY_REQUIRED",
                    "confidenceScore", 0.0,
                    "ocrAvailable", false,
                    "remarks", "ID card OCR processing timed out or is temporarily unavailable. Please try again."
            );
        }
    }

    public boolean dispatchIdVerificationRequest(Long verificationId, String studentCode, String imageUrl) {
        if (!isConfigured()) {
            log.info("AI Engine base URL not configured. ID verification {} awaiting manual or callback review.", verificationId);
            return false;
        }
        try {
            Map<String, Object> payload = Map.of(
                    "verificationId", verificationId,
                    "studentCode", studentCode,
                    "imageUrl", imageUrl
            );
            HttpHeaders headers = buildHeaders(MediaType.APPLICATION_JSON);
            restTemplate.postForEntity(aiBaseUrl + "/v1/id-verification/analyze", new HttpEntity<>(payload, headers), String.class);
            return true;
        } catch (Exception ex) {
            log.warn("Failed to dispatch ID verification {} to AI Engine: {}", verificationId, ex.getMessage());
            return false;
        }
    }

    public Map<String, Object> analyzeMonitoringFrame(Long attemptId, byte[] imageBytes, String filename) {
        if (!isConfigured()) {
            return null;
        }
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("attemptId", String.valueOf(attemptId));
            body.add("file", new ByteArrayResource(imageBytes) {
                @Override
                public String getFilename() {
                    return filename != null ? filename : "frame.jpg";
                }
            });
            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<Map<String, Object>> res = monitoringRestTemplate.exchange(
                    aiBaseUrl + "/v1/monitoring/analyze-frame",
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    new ParameterizedTypeReference<>() {}
            );
            return res.getBody();
        } catch (Exception ex) {
            log.warn("Live AI monitoring frame analysis failed for attempt {}: {}", attemptId, ex.getMessage());
            return null;
        }
    }

    public void closeMonitoringSession(Long attemptId) {
        if (!isConfigured() || attemptId == null) {
            return;
        }
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("attemptId", String.valueOf(attemptId));
            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            restTemplate.postForEntity(aiBaseUrl + "/v1/monitoring/close-session", new HttpEntity<>(body, headers), String.class);
        } catch (Exception ignored) {
        }
    }

    public Map<String, Object> analyzeMonitoringPose(Long attemptId, byte[] imageBytes, String filename) {
        if (!isConfigured()) {
            return null;
        }
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("attemptId", String.valueOf(attemptId));
            String safeName = (filename != null && !filename.isBlank()) ? filename : "pose.jpg";
            body.add("file", new ByteArrayResource(imageBytes) {
                @Override
                public String getFilename() {
                    return safeName;
                }
            });
            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<Map<String, Object>> res = monitoringRestTemplate.exchange(
                    endpoint("/v1/monitoring/analyze-pose"),
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    new ParameterizedTypeReference<>() {}
            );
            return res.getBody();
        } catch (Exception ex) {
            log.debug("Fast pose analysis failed for attempt {}: {}", attemptId, ex.getMessage());
            return null;
        }
    }

    public Map<String, Object> checkFaceFrameQuality(byte[] liveCaptureBytes, String liveFilename) {
        if (!isConfigured()) {
            return Map.of("ready", true, "status", "OK_NO_DETECTOR", "message", "Ready to capture.");
        }
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            String liveName = (liveFilename != null && !liveFilename.isBlank()) ? liveFilename : "preview.jpg";
            body.add("livePhoto", new ByteArrayResource(liveCaptureBytes) {
                @Override
                public String getFilename() {
                    return liveName;
                }
            });
            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<Map<String, Object>> res = monitoringRestTemplate.exchange(
                    endpoint("/v1/identity/check-frame-quality"),
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    new ParameterizedTypeReference<>() {}
            );
            return res.getBody() != null ? res.getBody() : Map.of("ready", true, "status", "OK", "message", "Ready to capture.");
        } catch (Exception ex) {
            return Map.of("ready", true, "status", "PREVIEW_UNAVAILABLE", "message", "Position your face clearly inside the guide.");
        }
    }

    public Map<String, Object> verifyFaceIdentity(
            byte[] referencePhotoBytes,
            String referenceFilename,
            byte[] liveCaptureBytes,
            String liveFilename
    ) {
        if (!isConfigured()) {
            return Map.of(
                    "matched", false,
                    "status", "ENGINE_UNAVAILABLE",
                    "message", "Identity verification service is not configured."
            );
        }
        try {
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            String refName = (referenceFilename != null && !referenceFilename.isBlank()) ? referenceFilename : "reference.jpg";
            String liveName = (liveFilename != null && !liveFilename.isBlank()) ? liveFilename : "live_capture.jpg";
            body.add("referencePhoto", new ByteArrayResource(referencePhotoBytes) {
                @Override
                public String getFilename() {
                    return refName;
                }
            });
            body.add("livePhoto", new ByteArrayResource(liveCaptureBytes) {
                @Override
                public String getFilename() {
                    return liveName;
                }
            });
            HttpHeaders headers = buildHeaders(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<Map<String, Object>> res = monitoringRestTemplate.exchange(
                    endpoint("/v1/identity/verify-face"),
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    new ParameterizedTypeReference<>() {}
            );
            return res.getBody() != null ? res.getBody() : Map.of(
                    "matched", false,
                    "status", "ENGINE_UNAVAILABLE",
                    "message", "Identity verification service returned an empty response."
            );
        } catch (HttpStatusCodeException ex) {
            log.warn("Face identity verification HTTP error: {}", ex.getResponseBodyAsString());
            return Map.of(
                    "matched", false,
                    "status", "ENGINE_UNAVAILABLE",
                    "message", extractFastApiDetail(ex.getResponseBodyAsString(), "Identity verification service returned an error.")
            );
        } catch (Exception ex) {
            log.warn("Face identity verification unreachable: {}", ex.getMessage());
            return Map.of(
                    "matched", false,
                    "status", "ENGINE_UNAVAILABLE",
                    "message", "Identity verification service is temporarily unavailable. Please try again."
            );
        }
    }

    private HttpHeaders buildHeaders(MediaType mediaType) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(mediaType);
        if (aiApiKey != null && !aiApiKey.isBlank()) {
            headers.set("X-AI-API-Key", aiApiKey);
        }
        return headers;
    }

    private String extractFastApiDetail(String rawBody, String fallback) {
        if (rawBody == null || rawBody.isBlank()) return fallback;
        try {
            JsonNode node = objectMapper.readTree(rawBody);
            if (node.has("detail")) {
                return node.get("detail").asText(fallback);
            }
        } catch (Exception ignored) {
        }
        return fallback + ": " + rawBody;
    }
}
