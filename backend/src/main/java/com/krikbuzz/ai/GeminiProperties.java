package com.krikbuzz.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Google Gemini settings. REST shape verified against Google's published discovery document for
 * generativelanguage v1beta (POST models/{model}:generateContent). The key only comes from GEMINI_API_KEY.
 */
@ConfigurationProperties(prefix = "krikbuzz.ai")
public record GeminiProperties(
        @DefaultValue("https://generativelanguage.googleapis.com/v1beta") String baseUrl,
        String apiKey,
        @DefaultValue("gemini-3.8-flash") String model,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("30s") Duration readTimeout,
        @DefaultValue("1") int maxRetries,
        @DefaultValue("0.6") double temperature,
        @DefaultValue("low") String thinkingLevel,
        @DefaultValue("1024") int thinkingTokenHeadroom,
        @DefaultValue("false") boolean commentaryEnabled,
        @DefaultValue("false") boolean moderationEnabled,
        @DefaultValue("10") int askPerUserPerMinute) {

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }
}
