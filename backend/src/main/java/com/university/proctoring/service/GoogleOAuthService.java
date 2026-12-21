package com.university.proctoring.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

@Service
public class GoogleOAuthService {

    private static final String SCOPE = "https://www.googleapis.com/auth/forms.body.readonly";

    @Value("${google.oauth.client-id:}")
    private String clientId;

    @Value("${google.oauth.client-secret:}")
    private String clientSecret;

    @Value("${google.oauth.redirect-uri:http://localhost:8080/api/oauth/google/callback}")
    private String redirectUri;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newHttpClient();

    // Server-side token storage (never exposed to frontend or localStorage)
    private volatile String accessToken;
    private volatile String refreshToken;
    private volatile Instant expiresAt = Instant.EPOCH;
    private volatile String pendingState;

    public boolean isConfigured() {
        return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank();
    }

    public boolean isConnected() {
        return (accessToken != null && !accessToken.isBlank()) || (refreshToken != null && !refreshToken.isBlank());
    }

    public String buildAuthorizationUrl() {
        if (!isConfigured()) {
            throw new IllegalStateException(
                "Google OAuth 2.0 is not configured on the server. Set GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET environment variables."
            );
        }
        pendingState = UUID.randomUUID().toString();
        return "https://accounts.google.com/o/oauth2/v2/auth"
            + "?client_id=" + enc(clientId)
            + "&redirect_uri=" + enc(redirectUri)
            + "&response_type=code"
            + "&scope=" + enc(SCOPE)
            + "&access_type=offline"
            + "&prompt=consent"
            + "&state=" + enc(pendingState);
    }

    public void exchangeCodeForTokens(String code, String state) {
        if (pendingState != null && state != null && !pendingState.equals(state)) {
            throw new IllegalStateException("Invalid OAuth state parameter.");
        }
        try {
            String body = "code=" + enc(code)
                + "&client_id=" + enc(clientId)
                + "&client_secret=" + enc(clientSecret)
                + "&redirect_uri=" + enc(redirectUri)
                + "&grant_type=authorization_code";

            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://oauth2.googleapis.com/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 400) {
                throw new IllegalStateException("Google token exchange failed (HTTP " + res.statusCode() + ").");
            }
            JsonNode json = objectMapper.readTree(res.body());
            this.accessToken = json.path("access_token").asText(null);
            if (json.has("refresh_token")) {
                this.refreshToken = json.path("refresh_token").asText(null);
            }
            long expiresIn = json.path("expires_in").asLong(3600);
            this.expiresAt = Instant.now().plusSeconds(Math.max(60, expiresIn - 60));
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to complete Google OAuth exchange: " + ex.getMessage(), ex);
        }
    }

    public String getValidAccessToken() {
        if (!isConnected()) {
            throw new IllegalStateException(
                "Google account is not connected. Please click 'Connect Google Account' to authorize Google Forms read-only access."
            );
        }
        if (accessToken != null && Instant.now().isBefore(expiresAt)) {
            return accessToken;
        }
        if (refreshToken != null && !refreshToken.isBlank() && isConfigured()) {
            refreshAccessToken();
            return accessToken;
        }
        return accessToken;
    }

    private void refreshAccessToken() {
        try {
            String body = "client_id=" + enc(clientId)
                + "&client_secret=" + enc(clientSecret)
                + "&refresh_token=" + enc(refreshToken)
                + "&grant_type=refresh_token";

            HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://oauth2.googleapis.com/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 400) {
                disconnect();
                throw new IllegalStateException("Google OAuth session expired. Please reconnect your Google account.");
            }
            JsonNode json = objectMapper.readTree(res.body());
            this.accessToken = json.path("access_token").asText(null);
            long expiresIn = json.path("expires_in").asLong(3600);
            this.expiresAt = Instant.now().plusSeconds(Math.max(60, expiresIn - 60));
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to refresh Google access token: " + ex.getMessage(), ex);
        }
    }

    public void disconnect() {
        this.accessToken = null;
        this.refreshToken = null;
        this.expiresAt = Instant.EPOCH;
    }

    private static String enc(String val) {
        return URLEncoder.encode(val != null ? val : "", StandardCharsets.UTF_8);
    }
}
