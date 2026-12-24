package com.university.proctoring.security;

import com.university.proctoring.exception.ForbiddenException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

public final class SecurityUtils {

    private SecurityUtils() {}

    public static Optional<AuthenticatedUser> getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return Optional.of(user);
        }
        return Optional.empty();
    }

    public static boolean isOfficer() {
        return getCurrentUser().map(u -> "ROLE_PLACEMENT_OFFICER".equals(u.authority())).orElse(false);
    }

    public static boolean isStudent() {
        return getCurrentUser().map(u -> "ROLE_STUDENT".equals(u.authority())).orElse(false);
    }

    /**
     * Enforces that if the HTTP request is authenticated as a student,
     * the requested studentId must match their own authenticated studentId.
     * In non-HTTP service/test contexts with no security principal, returns the requested id.
     */
    public static Long resolveAuthorizedStudentId(Long requestedStudentId) {
        Optional<AuthenticatedUser> opt = getCurrentUser();
        if (opt.isEmpty()) {
            return requestedStudentId;
        }
        AuthenticatedUser user = opt.get();
        if ("ROLE_PLACEMENT_OFFICER".equals(user.authority())) {
            return requestedStudentId;
        }
        if (user.studentId() == null) {
            throw new ForbiddenException("Authenticated student account is not linked to a student profile.");
        }
        if (requestedStudentId != null && !user.studentId().equals(requestedStudentId)) {
            throw new ForbiddenException("Students can only access their own records.");
        }
        return user.studentId();
    }

    public static void assertOfficerOnly() {
        Optional<AuthenticatedUser> opt = getCurrentUser();
        if (opt.isPresent() && !"ROLE_PLACEMENT_OFFICER".equals(opt.get().authority())) {
            throw new ForbiddenException("Officer authorization required.");
        }
    }
}
