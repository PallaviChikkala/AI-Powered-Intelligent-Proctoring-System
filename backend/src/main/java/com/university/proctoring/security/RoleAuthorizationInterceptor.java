package com.university.proctoring.security;

import com.university.proctoring.exception.ForbiddenException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class RoleAuthorizationInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RequiredRole annotation = handlerMethod.getMethodAnnotation(RequiredRole.class);
        if (annotation == null) {
            annotation = handlerMethod.getBeanType().getAnnotation(RequiredRole.class);
        }
        if (annotation == null || annotation.value().length == 0) {
            return true;
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof AuthenticatedUser)) {
            throw new ForbiddenException("Authentication required to access this resource.");
        }

        Set<String> granted = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());

        boolean allowed = Arrays.stream(annotation.value()).anyMatch(granted::contains);
        if (!allowed) {
            throw new ForbiddenException("Access denied: insufficient role privileges.");
        }
        return true;
    }
}
