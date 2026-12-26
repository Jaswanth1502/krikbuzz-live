package com.krikbuzz.integration.cricket;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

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
        @DefaultValue("false") boolean pollingEnabled,
        @DefaultValue("10m") Duration pollInterval,
        @DefaultValue("24h") Duration seriesRefreshInterval,
        @DefaultValue("6h") Duration currentMatchesRefreshInterval,
        @DefaultValue("10") int maxFollowedSeries,
        @DefaultValue("10") int scorecardCost,
        @DefaultValue("2") int scorecardDailyLimit,
        @DefaultValue("30") int scorecardAutoDailyHits,
        @DefaultValue({"India", "tour of", "Big Bash", "SA20", "Bangladesh Premier League", "ILT20",
                "Indian Premier League", "World Cup"}) List<String> seriesSearches) {

    @ConstructorBinding
    public CricketDataProperties {
    }

    public CricketDataProperties(String baseUrl, String apiKey, Duration connectTimeout, Duration readTimeout,
                                 int maxRetries, Duration retryBackoff, int dailyLimit, int dailyReserve,
                                 Duration currentMatchesCacheTtl, Duration matchInfoCacheTtl, boolean pollingEnabled) {
        this(baseUrl, apiKey, connectTimeout, readTimeout, maxRetries, retryBackoff, dailyLimit, dailyReserve,
                currentMatchesCacheTtl, matchInfoCacheTtl, pollingEnabled,
                Duration.ofMinutes(10), Duration.ofHours(24), Duration.ofHours(6), 10, 10, 2, 30,
                List.of("India", "tour of", "Big Bash", "SA20", "Bangladesh Premier League", "ILT20",
                        "Indian Premier League", "World Cup"));
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    /** Requests we allow ourselves per UTC day, keeping a reserve for manual admin checks. */
    public int automaticBudget() {
        return Math.max(0, dailyLimit - dailyReserve);
    }
}
