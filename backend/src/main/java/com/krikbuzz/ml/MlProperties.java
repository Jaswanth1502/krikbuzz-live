package com.krikbuzz.ml;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/** Location of the Python ML service. Empty base URL = win probability is off. */
@ConfigurationProperties(prefix = "krikbuzz.ml")
public record MlProperties(String baseUrl,
                           @DefaultValue("2s") Duration connectTimeout,
                           @DefaultValue("5s") Duration readTimeout,
                           @DefaultValue("10s") Duration wakeRetryDelay) {

    public boolean isEnabled() {
        return baseUrl != null && !baseUrl.isBlank();
    }
}
