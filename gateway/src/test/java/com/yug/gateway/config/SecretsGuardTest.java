package com.yug.gateway.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SecretsGuardTest {

    private static final String GOOD_ADMIN = "a-long-random-admin-key-1234";
    private static final String GOOD_JWT = "a-long-random-jwt-secret-that-is-over-32-chars";

    @Test
    void rejectsTheDefaultAdminKey() {
        assertThatThrownBy(() -> new SecretsGuard("change-me-admin-key", GOOD_JWT))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_API_KEY");
    }

    @Test
    void rejectsAShortAdminKey() {
        assertThatThrownBy(() -> new SecretsGuard("short", GOOD_JWT))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsTheDevelopmentJwtSecret() {
        assertThatThrownBy(() -> new SecretsGuard(GOOD_ADMIN, "dev-only-jwt-secret-key-please-change-it-123456"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
    }

    @Test
    void acceptsStrongSecrets() {
        assertThatCode(() -> new SecretsGuard(GOOD_ADMIN, GOOD_JWT)).doesNotThrowAnyException();
    }
}