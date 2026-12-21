package com.university.proctoring.integration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;

/**
 * Dedicated outbound HTTP adapter to the independently hosted Deep Learning / AI microservice.
 * When AI_ENGINE_BASE_URL is not configured, dispatches gracefully stay in integration-ready staging mode.
 */
@Component
public class AiEngineClient {

    private static final Logger log = LoggerFactory.getLogger(AiEngineClient.class);

    @Value("${app.ai.base-url:}")
    private String aiBaseUrl;

    @Value("${app.ai.api-key:}")
    private String aiApiKey;

    private final RestTemplate restTemplate = new RestTemplate();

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

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            if (aiApiKey != null && !aiApiKey.isBlank()) {
                headers.set("X-AI-API-Key", aiApiKey);
            }
            restTemplate.postForEntity(aiBaseUrl + "/v1/questions/generate", new HttpEntity<>(payload, headers), String.class);
            return true;
        } catch (Exception ex) {
            log.warn("Failed to reach external AI Engine for StudyMaterial {}: {}", studyMaterialId, ex.getMessage());
            return false;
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
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            if (aiApiKey != null && !aiApiKey.isBlank()) {
                headers.set("X-AI-API-Key", aiApiKey);
            }
            restTemplate.postForEntity(aiBaseUrl + "/v1/id-verification/analyze", new HttpEntity<>(payload, headers), String.class);
            return true;
        } catch (Exception ex) {
            log.warn("Failed to dispatch ID verification {} to AI Engine: {}", verificationId, ex.getMessage());
            return false;
        }
    }
}
