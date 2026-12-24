package com.university.proctoring.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Service
public class JwtService {

    @Value("${app.jwt.secret}")
    private String secret;

    @Value("${app.jwt.expiration-ms:3600000}")
    private long expirationMs;

    @Value("${app.jwt.refresh-expiration-ms:604800000}")
    private long refreshExpirationMs;

    private SecretKey getKey() {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        return Keys.hmacShaKeyFor(bytes);
    }

    public String generateAccessToken(Long userId, String email, String role) {
        return Jwts.builder()
            .subject(email)
            .claim("uid", userId)
            .claim("role", role)
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + expirationMs))
            .signWith(getKey())
            .compact();
    }

    public String generateRefreshToken(Long userId, String email, String role) {
        return Jwts.builder()
            .subject(email)
            .claim("uid", userId)
            .claim("role", role)
            .claim("type", "refresh")
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + refreshExpirationMs))
            .signWith(getKey())
            .compact();
    }

    public String generateMasterSheetAccessToken(Long userId, String email, long ttlMs) {
        return Jwts.builder()
            .subject(email)
            .claim("uid", userId)
            .claim("scope", "MASTER_SHEET")
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + ttlMs))
            .signWith(getKey())
            .compact();
    }

    public boolean isValidMasterSheetAccessToken(String token, String expectedEmail) {
        if (token == null || token.isBlank() || expectedEmail == null || expectedEmail.isBlank()) {
            return false;
        }
        try {
            Claims claims = parseClaims(token.trim());
            return "MASTER_SHEET".equals(claims.get("scope", String.class))
                && expectedEmail.equalsIgnoreCase(claims.getSubject());
        } catch (Exception ex) {
            return false;
        }
    }

    public Claims parseClaims(String token) {
        return Jwts.parser()
            .verifyWith(getKey())
            .build()
            .parseSignedClaims(token)
            .getPayload();
    }
}
