package com.krikbuzz.integration.cricket;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * CricketData (cricapi.com) settings. The key only ever comes from the CRICKETDATA_API_KEY environment variable.
 * Base URL and endpoints follow CricketData's published OpenAPI description; re-verify after registration.
 */
@ConfigurationProperties(prefix = "krikbuzz.cricketdata")
public record CricketDataProperties(
        @DefaultValue("https://api.cricapi.com/v1") String baseUrl,
        String apiKey,
        @DefaultValue("3s") Duration connectTimeout,
        @DefaultValue("8s") Duration readTimeout,
        @DefaultValue("2") int maxRetries,
        @DefaultValue("500ms") Duration retryBackoff,
        @DefaultValue("100") int dailyLimit,
        @DefaultValue("10") int dailyReserve,
        @DefaultValue("10m") Duration currentMatchesCacheTtl,
        @DefaultValue("3m") Duration matchInfoCacheTtl,
        @DefaultValue("false") boolean pollingEnabled) {

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    /** Requests we allow ourselves per UTC day, keeping a reserve for manual admin checks. */
    public int automaticBudget() {
        return Math.max(0, dailyLimit - dailyReserve);
    }
}
