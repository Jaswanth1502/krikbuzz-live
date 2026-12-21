package com.krikbuzz.auth;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtConfigTest {

    @Test
    void refusesMissingOrShortSecret() {
        JwtConfig config = new JwtConfig();
        for (String secret : new String[]{null, "", "too-short"}) {
            SecurityProperties props = new SecurityProperties(
                    new SecurityProperties.Jwt(secret, "krikbuzz", Duration.ofMinutes(15)), Duration.ofDays(14), null);
            assertThatThrownBy(() -> config.jwtSigningKey(props))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("JWT_SECRET");
        }
    }
}
