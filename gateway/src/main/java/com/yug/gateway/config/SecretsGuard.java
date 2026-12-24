package com.yug.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** In the "prod" profile the gateway refuses to start with the development default secrets. */
@Component
@Profile("prod")
public class SecretsGuard {

    static final String DEFAULT_ADMIN_KEY = "change-me-admin-key";

    public SecretsGuard(@Value("${gateway.admin.key:}") String adminKey,
                        @Value("${gateway.jwt.secret:}") String jwtSecret) {
        if (adminKey.length() < 16 || adminKey.equals(DEFAULT_ADMIN_KEY)) {
            throw new IllegalStateException(
                    "ADMIN_API_KEY must be a random value of at least 16 characters in the prod profile");
        }
        if (jwtSecret.length() < 32 || jwtSecret.startsWith("dev-only")) {
            throw new IllegalStateException(
                    "JWT_SECRET must be a random value of at least 32 characters in the prod profile");
        }
    }
}