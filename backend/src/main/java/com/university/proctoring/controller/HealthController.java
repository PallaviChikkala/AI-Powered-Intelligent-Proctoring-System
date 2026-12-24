package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.integration.AiEngineClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final DataSource dataSource;
    private final AiEngineClient aiEngineClient;

    public HealthController(DataSource dataSource, AiEngineClient aiEngineClient) {
        this.dataSource = dataSource;
        this.aiEngineClient = aiEngineClient;
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("status", "UP");
        info.put("aiEngineConfigured", aiEngineClient.isConfigured());
        info.put("aiServiceUrl", aiEngineClient.getAiBaseUrl());
        Map<String, Object> aiHealth = aiEngineClient.checkHealth();
        info.put("aiServiceUp", Boolean.TRUE.equals(aiHealth.get("up")));
        info.put("aiHealth", aiHealth);
        try (Connection conn = dataSource.getConnection()) {
            info.put("database", conn.getMetaData().getDatabaseProductName());
            info.put("databaseConnected", !conn.isClosed());
        } catch (Exception ex) {
            info.put("databaseConnected", false);
            info.put("databaseError", ex.getMessage());
        }
        return ApiResponse.ok(info);
    }
}
