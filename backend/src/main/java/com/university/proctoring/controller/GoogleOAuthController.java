package com.university.proctoring.controller;

import com.university.proctoring.dto.ApiResponse;
import com.university.proctoring.security.RequiredRole;
import com.university.proctoring.service.GoogleOAuthService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/oauth/google")
public class GoogleOAuthController {

    private final GoogleOAuthService googleOAuthService;

    public GoogleOAuthController(GoogleOAuthService googleOAuthService) {
        this.googleOAuthService = googleOAuthService;
    }

    @GetMapping("/status")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<ApiResponse<Map<String, Object>>> status() {
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
            "configured", googleOAuthService.isConfigured(),
            "connected", googleOAuthService.isConnected()
        )));
    }

    @GetMapping("/authorize")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<ApiResponse<Map<String, String>>> authorize() {
        String url = googleOAuthService.buildAuthorizationUrl();
        return ResponseEntity.ok(ApiResponse.ok(Map.of("authorizationUrl", url)));
    }

    @GetMapping(value = "/callback", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> callback(
        @RequestParam(required = false) String code,
        @RequestParam(required = false) String state,
        @RequestParam(required = false) String error
    ) {
        if (error != null) {
            return ResponseEntity.badRequest().body(
                "<html><body style='font-family:sans-serif;padding:24px'><h3>Google Authorization Cancelled</h3><p>" + error + "</p></body></html>"
            );
        }
        googleOAuthService.exchangeCodeForTokens(code, state);
        return ResponseEntity.ok(
            "<html><body style='font-family:sans-serif;padding:24px'><h3>Google Account Connected</h3><p>You may close this window and click <strong>Import Questions</strong> in UniProctor.</p><script>if(window.opener){window.opener.postMessage('google-oauth-connected','*');}window.close();</script></body></html>"
        );
    }

    @PostMapping("/disconnect")
    @RequiredRole({"ROLE_PLACEMENT_OFFICER"})
    public ResponseEntity<ApiResponse<Void>> disconnect() {
        googleOAuthService.disconnect();
        return ResponseEntity.ok(ApiResponse.ok("Google account disconnected", null));
    }
}
