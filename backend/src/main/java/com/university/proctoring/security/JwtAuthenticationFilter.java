package com.university.proctoring.security;

import com.university.proctoring.entity.UserAccount;
import com.university.proctoring.repository.UserAccountRepository;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String ACCESS_COOKIE = "uniproctor_access_token";

    private final JwtService jwtService;
    private final UserAccountRepository userAccountRepository;
    private final com.university.proctoring.service.MasterSheetAuthorizationService masterSheetAuthService;

    public JwtAuthenticationFilter(
            JwtService jwtService,
            UserAccountRepository userAccountRepository,
            com.university.proctoring.service.MasterSheetAuthorizationService masterSheetAuthService
    ) {
        this.jwtService = jwtService;
        this.userAccountRepository = userAccountRepository;
        this.masterSheetAuthService = masterSheetAuthService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            String token = resolveToken(request);
            if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                Claims claims = jwtService.parseClaims(token);
                if (!"refresh".equals(claims.get("type", String.class))) {
                    String email = claims.getSubject();
                    UserAccount acc = email != null
                            ? userAccountRepository.findByEmailIgnoreCase(email).orElse(null)
                            : null;
                    if (acc != null && Boolean.TRUE.equals(acc.getActive()) && Boolean.TRUE.equals(acc.getEmailVerified())) {
                        String authority = mapRoleToAuthority(acc.getRole());
                        boolean allowed = !"ROLE_STUDENT".equals(authority)
                                || masterSheetAuthService.isStudentAccountAuthorized(acc);
                        if (allowed) {
                            AuthenticatedUser principal = new AuthenticatedUser(
                                    acc.getId(),
                                    acc.getEmail(),
                                    acc.getRole(),
                                    authority,
                                    acc.getStudentId(),
                                    acc.getAdminId(),
                                    acc.getFullName()
                            );
                            UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                                    principal,
                                    null,
                                    List.of(new SimpleGrantedAuthority(authority))
                            );
                            SecurityContextHolder.getContext().setAuthentication(auth);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            SecurityContextHolder.clearContext();
        }

        filterChain.doFilter(request, response);
    }

    public static String mapRoleToAuthority(String role) {
        if ("OFFICER".equalsIgnoreCase(role) || "ROLE_PLACEMENT_OFFICER".equalsIgnoreCase(role)) {
            return "ROLE_PLACEMENT_OFFICER";
        }
        return "ROLE_STUDENT";
    }

    private String resolveToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7).trim();
        }
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (ACCESS_COOKIE.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }
}
