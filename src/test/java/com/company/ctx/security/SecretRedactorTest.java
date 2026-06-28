package com.company.ctx.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecretRedactorTest {

    @Test
    void redactsPasswordAssignments() {
        String redacted = new SecretRedactor().redact("spring.datasource.password=mysecret");

        assertThat(redacted).isEqualTo("spring.datasource.password=[REDACTED]");
    }

    @Test
    void redactsBearerTokens() {
        String redacted = new SecretRedactor().redact("Authorization: Bearer abc.def.ghi");

        assertThat(redacted).isEqualTo("Authorization: Bearer [REDACTED]");
    }

    @Test
    void redactsJdbcCredentials() {
        String redacted = new SecretRedactor().redact("jdbc:postgresql://user:pass@localhost:5432/app");

        assertThat(redacted).isEqualTo("jdbc:postgresql://[REDACTED]@localhost:5432/app");
    }
}
