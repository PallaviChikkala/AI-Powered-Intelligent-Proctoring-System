package com.university.proctoring.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Architectural placeholder for Phase-2 Spring Security / JWT RBAC enforcement.
 * Marks controller methods with their target institutional roles (ROLE_STUDENT, ROLE_PLACEMENT_OFFICER).
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiredRole {
    String[] value();
}
