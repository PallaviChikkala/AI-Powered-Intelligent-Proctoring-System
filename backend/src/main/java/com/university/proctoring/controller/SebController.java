package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.entity.Examination;
import com.university.proctoring.exception.ResourceNotFoundException;
import com.university.proctoring.repository.ExaminationRepository;
import com.university.proctoring.security.RequiredRole;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Official Safe Exam Browser (SEB) integration endpoints.
 * Generates exam-specific .seb XML plist configurations and validates official SEB
 * X-SafeExamBrowser-ConfigKeyHash / X-SafeExamBrowser-RequestHash headers.
 */
@RestController
@RequestMapping("/api/seb")
public class SebController {

    private final ExaminationRepository examinationRepository;

    @Value("${app.frontend.base-url:http://localhost:5173}")
    private String frontendBaseUrl;

    @Value("${app.seb.expected-config-key:}")
    private String expectedConfigKey;

    public SebController(ExaminationRepository examinationRepository) {
        this.examinationRepository = examinationRepository;
    }

    @GetMapping("/config/{examinationId}")
    public ResponseEntity<byte[]> downloadSebConfig(@PathVariable Long examinationId) {
        Examination exam = examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));

        String startUrl = frontendBaseUrl.replaceAll("/+$", "") + "/student/exam/" + exam.getId() + "/ready";
        String quitUrl = frontendBaseUrl.replaceAll("/+$", "") + "/student/results";
        String plist = buildSebPlistXml(startUrl, quitUrl, exam.getExamCode(), exam.getTitle());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/seb"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"exam-" + exam.getExamCode() + ".seb\"");
        return ResponseEntity.ok()
                .headers(headers)
                .body(plist.getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/status/{examinationId}")
    @RequiredRole({"ROLE_STUDENT", "ROLE_PLACEMENT_OFFICER"})
    public ApiResponse<Map<String, Object>> verifySebStatus(
            @PathVariable Long examinationId,
            HttpServletRequest request
    ) {
        Examination exam = examinationRepository.findById(examinationId)
                .orElseThrow(() -> new ResourceNotFoundException("Examination not found: " + examinationId));

        String configKeyHash = request.getHeader("X-SafeExamBrowser-ConfigKeyHash");
        String requestHash = request.getHeader("X-SafeExamBrowser-RequestHash");
        String userAgent = request.getHeader("User-Agent");

        boolean hasOfficialSebHeader = (configKeyHash != null && !configKeyHash.isBlank())
                || (requestHash != null && !requestHash.isBlank());
        boolean hashMatches = verifySebHeaderHash(request, configKeyHash, requestHash);
        boolean verified = hasOfficialSebHeader && hashMatches;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("examinationId", exam.getId());
        result.put("examCode", exam.getExamCode());
        result.put("requireSafeExamBrowser", Boolean.TRUE.equals(exam.getRequireSafeExamBrowser()));
        result.put("sebHeaderPresent", hasOfficialSebHeader);
        result.put("sebVerified", verified);
        result.put("userAgentContainsSeb", userAgent != null && userAgent.toUpperCase().contains("SEB"));
        result.put("configDownloadUrl", "/api/seb/config/" + exam.getId());
        result.put("note", "Official verification uses X-SafeExamBrowser-ConfigKeyHash / X-SafeExamBrowser-RequestHash headers, not User-Agent alone.");
        return ApiResponse.ok(result);
    }

    public boolean verifySebHeaderHash(HttpServletRequest request, String configKeyHash, String requestHash) {
        if ((configKeyHash == null || configKeyHash.isBlank()) && (requestHash == null || requestHash.isBlank())) {
            return false;
        }
        if (expectedConfigKey == null || expectedConfigKey.isBlank()) {
            // In development when no pinned server-side key is configured, require a valid 64-hex SHA-256 hash header
            String candidate = (configKeyHash != null && !configKeyHash.isBlank()) ? configKeyHash.trim() : requestHash.trim();
            return candidate.matches("^[a-fA-F0-9]{64}$");
        }
        try {
            String fullUrl = request.getRequestURL().toString();
            String query = request.getQueryString();
            if (query != null && !query.isBlank()) {
                fullUrl += "?" + query;
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String expectedHash = HexFormat.of().formatHex(
                    md.digest((fullUrl + expectedConfigKey.trim()).getBytes(StandardCharsets.UTF_8))
            );
            return (configKeyHash != null && expectedHash.equalsIgnoreCase(configKeyHash.trim()))
                    || (requestHash != null && expectedHash.equalsIgnoreCase(requestHash.trim()));
        } catch (Exception ex) {
            return false;
        }
    }

    private String buildSebPlistXml(String startUrl, String quitUrl, String examCode, String examTitle) {
        String safeCode = escapeXml(examCode);
        String safeTitle = escapeXml(examTitle);
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <dict>
                    <key>startURL</key>
                    <string>%s</string>
                    <key>quitURL</key>
                    <string>%s</string>
                    <key>quitURLConfirm</key>
                    <true/>
                    <key>allowQuit</key>
                    <true/>
                    <key>sendBrowserExamKey</key>
                    <true/>
                    <key>browserViewMode</key>
                    <integer>1</integer>
                    <key>createNewDesktop</key>
                    <true/>
                    <key>killExplorerShell</key>
                    <false/>
                    <key>enableAppSwitcherCheck</key>
                    <true/>
                    <key>allowSwitchToApplications</key>
                    <false/>
                    <key>showTaskBar</key>
                    <false/>
                    <key>enableBrowserWindowToolbar</key>
                    <false/>
                    <key>allowAudioCapture</key>
                    <true/>
                    <key>allowVideoCapture</key>
                    <true/>
                    <key>allowScreenSharing</key>
                    <true/>
                    <key>browserWindowAllowReload</key>
                    <true/>
                    <key>examKeySalt</key>
                    <string>UNIPROCTOR-%s</string>
                    <key>originatorVersion</key>
                    <string>UniProctor SEB Integration (%s)</string>
                </dict>
                </plist>
                """.formatted(escapeXml(startUrl), escapeXml(quitUrl), safeCode, safeTitle);
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
