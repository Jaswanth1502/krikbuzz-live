package com.krikbuzz.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "krikbuzz.security")
public record SecurityProperties(Jwt jwt, Duration refreshTokenTtl, BootstrapAdmin bootstrapAdmin) {

    public record Jwt(String secret, String issuer, Duration accessTokenTtl) {
    }

    public record BootstrapAdmin(String email, String username, String password) {
        public boolean isConfigured() {
            return email != null && !email.isBlank() && password != null && !password.isBlank();
        }
    }
}
