package com.university.proctoring.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Validates that required database, SMTP, and JWT configuration values are loaded
 * (from the project-root .env file or OS environment variables) before beans initialize.
 * Never logs or includes secret values in exception messages.
 */
public class RequiredConfigurationValidator implements EnvironmentPostProcessor, Ordered {

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication application) {
        List<String> activeProfiles = Arrays.asList(env.getActiveProfiles());
        if (activeProfiles.contains("h2")) {
            return;
        }

        List<String> errors = new ArrayList<>();

        // MySQL settings
        requireNonBlank(env, "spring.datasource.url", "DB_HOST/DB_PORT/DB_NAME", errors);
        requirePort(env, "DB_PORT", "3306", errors);
        requireNonBlank(env, "spring.datasource.username", "DB_USERNAME", errors);
        requireNonBlank(env, "spring.datasource.password", "DB_PASSWORD", errors);

        // SMTP settings
        requireNonBlank(env, "spring.mail.host", "SMTP_HOST", errors);
        requirePort(env, "spring.mail.port", "SMTP_PORT", errors);
        requireNonBlank(env, "spring.mail.username", "SMTP_USERNAME", errors);
        requireNonBlank(env, "spring.mail.password", "SMTP_PASSWORD", errors);
        requireNonBlank(env, "app.mail.from-email", "SMTP_FROM_EMAIL", errors);

        // JWT settings
        String jwtSecret = readPropertySafely(env, "app.jwt.secret", "JWT_SECRET", errors);
        if (jwtSecret != null) {
            if (jwtSecret.isBlank()) {
                errors.add("JWT_SECRET (blank)");
            } else if (jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
                errors.add("JWT_SECRET (must be at least 32 bytes for HMAC-SHA256)");
            }
        }
        requirePositiveLong(env, "app.jwt.expiration-ms", "JWT_EXPIRATION", errors);
        requirePositiveLong(env, "app.jwt.refresh-expiration-ms", "JWT_REFRESH_EXPIRATION", errors);

        if (!errors.isEmpty()) {
            throw new IllegalStateException(
                "Missing or invalid required configuration: " + String.join(", ", errors)
                    + ". Ensure the project-root .env file exists or these environment variables are set."
            );
        }
    }

    private void requireNonBlank(ConfigurableEnvironment env, String propertyKey, String envName, List<String> errors) {
        String value = readPropertySafely(env, propertyKey, envName, errors);
        if (value != null && value.isBlank()) {
            errors.add(envName + " (blank)");
        }
    }

    private void requirePort(ConfigurableEnvironment env, String keyOrEnv, String fallbackOrLabel, List<String> errors) {
        String value;
        String label;
        if (keyOrEnv.contains(".")) {
            label = fallbackOrLabel;
            value = readPropertySafely(env, keyOrEnv, label, errors);
        } else {
            label = keyOrEnv;
            value = env.getProperty(keyOrEnv, fallbackOrLabel);
        }
        if (value == null) {
            return;
        }
        try {
            int port = Integer.parseInt(value.trim());
            if (port < 1 || port > 65535) {
                errors.add(label + " (port out of range 1-65535)");
            }
        } catch (NumberFormatException ex) {
            errors.add(label + " (must be a valid integer port)");
        }
    }

    private void requirePositiveLong(ConfigurableEnvironment env, String propertyKey, String envName, List<String> errors) {
        String value = readPropertySafely(env, propertyKey, envName, errors);
        if (value == null) {
            return;
        }
        try {
            long parsed = Long.parseLong(value.trim());
            if (parsed <= 0) {
                errors.add(envName + " (must be > 0)");
            }
        } catch (NumberFormatException ex) {
            errors.add(envName + " (must be a positive integer)");
        }
    }

    private String readPropertySafely(ConfigurableEnvironment env, String propertyKey, String envName, List<String> errors) {
        try {
            String value = env.getProperty(propertyKey);
            if (value == null) {
                errors.add(envName + " (missing)");
            }
            return value;
        } catch (IllegalArgumentException ex) {
            errors.add(envName + " (missing)");
            return null;
        }
    }
}
