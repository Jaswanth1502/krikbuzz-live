package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Persists CricketData sync timestamps and followed series in Redis (with TTL) so restarting the backend
 * does not repeat daily discovery/import requests. Falls back to in-memory state if Redis is unavailable.
 */
@Component
public class CricketDataSyncStateStore {

    private static final Logger log = LoggerFactory.getLogger(CricketDataSyncStateStore.class);
    private static final String KEY_LAST_SERIES = "cricketdata:sync:last-series-discovery";
    private static final String KEY_LAST_CURRENT = "cricketdata:sync:last-current-matches";
    private static final String KEY_LAST_CRICSCORE = "cricketdata:sync:last-cricscore";
    private static final String KEY_FOLLOWED_SERIES = "cricketdata:sync:followed-series";
    private static final String KEY_SCORECARD_COUNT_PREFIX = "cricketdata:scorecard:count:";

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Clock clock;

    private final AtomicReference<Instant> memLastSeries = new AtomicReference<>();
    private final AtomicReference<Instant> memLastCurrent = new AtomicReference<>();
    private final AtomicReference<Instant> memLastCricScore = new AtomicReference<>();
    private final AtomicReference<List<SeriesSelector.SeriesSummary>> memFollowed = new AtomicReference<>(List.of());
    private final java.util.concurrent.ConcurrentHashMap<String, Integer> memScorecardCounts = new java.util.concurrent.ConcurrentHashMap<>();

    public CricketDataSyncStateStore(StringRedisTemplate redis, ObjectMapper mapper, Clock clock) {
        this.redis = redis;
        this.mapper = mapper;
        this.clock = clock;
    }

    public boolean isSeriesDiscoveryDue(Duration interval) {
        return isDue(KEY_LAST_SERIES, memLastSeries.get(), interval);
    }

    public boolean isCurrentMatchesDue(Duration interval) {
        return isDue(KEY_LAST_CURRENT, memLastCurrent.get(), interval);
    }

    public boolean isCricScoreDue(Duration interval) {
        return isDue(KEY_LAST_CRICSCORE, memLastCricScore.get(), interval);
    }

    public void markCricScoreDone(Duration ttl) {
        Instant now = clock.instant();
        memLastCricScore.set(now);
        Duration safeTtl = ttl.compareTo(Duration.ofMinutes(1)) < 0 ? Duration.ofMinutes(1) : ttl;
        try {
            redis.opsForValue().set(KEY_LAST_CRICSCORE, now.toString(), safeTtl);
        } catch (Exception e) {
            log.warn("Redis unavailable while saving cricScore timestamp: {}", e.getMessage());
        }
    }

    /** Limits manual scorecard refreshes per UTC day across restarts. */
    public boolean tryReserveScorecardCall(int maxPerDay) {
        if (maxPerDay <= 0) return false;
        String day = java.time.LocalDate.now(clock.withZone(java.time.ZoneOffset.UTC)).toString();
        String key = KEY_SCORECARD_COUNT_PREFIX + day;
        try {
            Long next = redis.opsForValue().increment(key);
            if (next != null) {
                if (next == 1L) redis.expire(key, Duration.ofHours(26));
                if (next > maxPerDay) {
                    redis.opsForValue().decrement(key);
                    return false;
                }
                memScorecardCounts.put(day, next.intValue());
                return true;
            }
        } catch (Exception e) {
            log.warn("Redis unavailable for scorecard daily limit check: {}", e.getMessage());
        }
        int cur = memScorecardCounts.getOrDefault(day, 0);
        if (cur >= maxPerDay) return false;
        memScorecardCounts.put(day, cur + 1);
        return true;
    }

    public void markSeriesDiscoveryDone(List<SeriesSelector.SeriesSummary> followed, Duration ttl) {
        Instant now = clock.instant();
        memLastSeries.set(now);
        memFollowed.set(List.copyOf(followed));
        Duration safeTtl = ttl.compareTo(Duration.ofHours(1)) < 0 ? Duration.ofHours(1) : ttl;
        try {
            redis.opsForValue().set(KEY_LAST_SERIES, now.toString(), safeTtl);
            redis.opsForValue().set(KEY_FOLLOWED_SERIES, mapper.writeValueAsString(followed), safeTtl);
        } catch (Exception e) {
            log.warn("Redis unavailable while saving series discovery state: {}", e.getMessage());
        }
    }

    public void markCurrentMatchesDone(Duration ttl) {
        Instant now = clock.instant();
        memLastCurrent.set(now);
        Duration safeTtl = ttl.compareTo(Duration.ofMinutes(10)) < 0 ? Duration.ofMinutes(10) : ttl;
        try {
            redis.opsForValue().set(KEY_LAST_CURRENT, now.toString(), safeTtl);
        } catch (Exception e) {
            log.warn("Redis unavailable while saving currentMatches timestamp: {}", e.getMessage());
        }
    }

    public List<SeriesSelector.SeriesSummary> followedSeries() {
        try {
            String raw = redis.opsForValue().get(KEY_FOLLOWED_SERIES);
            if (raw != null && !raw.isBlank()) {
                return mapper.readValue(raw, new TypeReference<>() { });
            }
        } catch (Exception e) {
            log.debug("Redis read skipped for followed series: {}", e.getMessage());
        }
        return memFollowed.get();
    }

    /** Clears in-memory and Redis sync timestamps (used by tests). */
    public void reset() {
        memLastSeries.set(null);
        memLastCurrent.set(null);
        memLastCricScore.set(null);
        memFollowed.set(List.of());
        memScorecardCounts.clear();
        try {
            String day = java.time.LocalDate.now(clock.withZone(java.time.ZoneOffset.UTC)).toString();
            redis.delete(List.of(KEY_LAST_SERIES, KEY_LAST_CURRENT, KEY_LAST_CRICSCORE, KEY_FOLLOWED_SERIES,
                    KEY_SCORECARD_COUNT_PREFIX + day));
        } catch (Exception ignored) { }
    }

    private boolean isDue(String key, Instant memFallback, Duration interval) {
        Instant last = readInstant(key);
        if (last == null) last = memFallback;
        if (last == null) return true;
        return Duration.between(last, clock.instant()).compareTo(interval) >= 0;
    }

    private Instant readInstant(String key) {
        try {
            String raw = redis.opsForValue().get(key);
            return raw == null || raw.isBlank() ? null : Instant.parse(raw.trim());
        } catch (Exception e) {
            log.debug("Redis read skipped for {}: {}", key, e.getMessage());
            return null;
        }
    }
}
