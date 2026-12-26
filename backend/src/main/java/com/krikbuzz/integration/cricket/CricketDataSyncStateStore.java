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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Persists CricketData sync timestamps, failure backoffs, pending partial retries and followed series in Redis
 * so restarting the backend does not repeat daily discovery/import requests. Followed series are kept for 7 days.
 * Falls back to in-memory state if Redis is unavailable.
 */
@Component
public class CricketDataSyncStateStore {

    private static final Logger log = LoggerFactory.getLogger(CricketDataSyncStateStore.class);
    public static final Duration FOLLOWED_SERIES_TTL = Duration.ofDays(7);

    private static final String KEY_LAST_SERIES = "cricketdata:sync:last-series-discovery";
    private static final String KEY_LAST_CURRENT = "cricketdata:sync:last-current-matches";
    private static final String KEY_LAST_CRICSCORE = "cricketdata:sync:last-cricscore";
    private static final String KEY_SERIES_BACKOFF = "cricketdata:sync:series-backoff-until";
    private static final String KEY_CURRENT_BACKOFF = "cricketdata:sync:current-backoff-until";
    private static final String KEY_FOLLOWED_SERIES = "cricketdata:sync:followed-series";
    private static final String KEY_PENDING_SEARCHES = "cricketdata:sync:pending-searches";
    private static final String KEY_PENDING_SERIES_INFO = "cricketdata:sync:pending-series-info";
    private static final String KEY_SCORECARD_COUNT_PREFIX = "cricketdata:scorecard:count:";
    private static final String KEY_SCORECARD_AUTO_PREFIX = "cricketdata:scorecard:auto-hits:";
    private static final String KEY_SCORECARD_COST = "cricketdata:scorecard:reported-cost";

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Clock clock;

    private final AtomicReference<Instant> memLastSeries = new AtomicReference<>();
    private final AtomicReference<Instant> memLastCurrent = new AtomicReference<>();
    private final AtomicReference<Instant> memLastCricScore = new AtomicReference<>();
    private final AtomicReference<Instant> memSeriesBackoff = new AtomicReference<>();
    private final AtomicReference<Instant> memCurrentBackoff = new AtomicReference<>();
    private final AtomicReference<List<SeriesSelector.SeriesSummary>> memFollowed = new AtomicReference<>(List.of());
    private final AtomicReference<Set<String>> memPendingSearches = new AtomicReference<>(Set.of());
    private final AtomicReference<Set<String>> memPendingSeriesInfo = new AtomicReference<>(Set.of());
    private final java.util.concurrent.ConcurrentHashMap<String, Integer> memScorecardCounts = new java.util.concurrent.ConcurrentHashMap<>();
    private final AtomicReference<Integer> memScorecardCost = new AtomicReference<>();

    public CricketDataSyncStateStore(StringRedisTemplate redis, ObjectMapper mapper, Clock clock) {
        this.redis = redis;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** True once per UTC day (right after 00:00 UTC) or when pending failed calls are ready to retry. */
    public boolean isSeriesDiscoveryDue(Duration interval) {
        if (isBackedOff(KEY_SERIES_BACKOFF, memSeriesBackoff.get())) return false;
        if (!pendingSearches().isEmpty() || !pendingSeriesInfo().isEmpty()) return true;
        Instant last = readInstant(KEY_LAST_SERIES);
        if (last == null) last = memLastSeries.get();
        if (last == null) return true;
        LocalDate lastDay = last.atOffset(ZoneOffset.UTC).toLocalDate();
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        return !lastDay.equals(today);
    }

    public boolean isCurrentMatchesDue(Duration interval) {
        if (isBackedOff(KEY_CURRENT_BACKOFF, memCurrentBackoff.get())) return false;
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
        return tryReserveDaily(KEY_SCORECARD_COUNT_PREFIX, 1, maxPerDay);
    }

    /** Reserves {@code hits} of the share of a UTC day that automatic scorecards may use, across restarts. */
    public boolean tryReserveAutoScorecardHits(int hits, int maxPerDay) {
        return tryReserveDaily(KEY_SCORECARD_AUTO_PREFIX, hits, maxPerDay);
    }

    private boolean tryReserveDaily(String prefix, int amount, int maxPerDay) {
        if (maxPerDay <= 0 || amount > maxPerDay) return false;
        String key = prefix + LocalDate.now(clock.withZone(ZoneOffset.UTC));
        try {
            Long next = redis.opsForValue().increment(key, amount);
            if (next != null) {
                if (next == amount) redis.expire(key, Duration.ofHours(26));
                if (next > maxPerDay) {
                    redis.opsForValue().decrement(key, amount);
                    return false;
                }
                memScorecardCounts.put(key, next.intValue());
                return true;
            }
        } catch (Exception e) {
            log.warn("Redis unavailable for scorecard daily limit check: {}", e.getMessage());
        }
        int cur = memScorecardCounts.getOrDefault(key, 0);
        if (cur + amount > maxPerDay) return false;
        memScorecardCounts.put(key, cur + amount);
        return true;
    }

    /** Hits CricketData reported ({@code info.hitsUsed}) for the last scorecard, or null before the first one. */
    public Integer reportedScorecardCost() {
        try {
            String raw = redis.opsForValue().get(KEY_SCORECARD_COST);
            if (raw != null) return Integer.valueOf(raw.trim());
        } catch (Exception e) {
            log.debug("Redis read skipped for scorecard cost: {}", e.getMessage());
        }
        return memScorecardCost.get();
    }

    public void saveReportedScorecardCost(int hits) {
        memScorecardCost.set(hits);
        try {
            redis.opsForValue().set(KEY_SCORECARD_COST, String.valueOf(hits));
        } catch (Exception e) {
            log.warn("Redis unavailable while saving scorecard cost: {}", e.getMessage());
        }
    }

    public void markSeriesDiscoveryDone(List<SeriesSelector.SeriesSummary> followed, Duration ttl) {
        Instant now = clock.instant();
        memLastSeries.set(now);
        memSeriesBackoff.set(null);
        memPendingSearches.set(Set.of());
        memPendingSeriesInfo.set(Set.of());
        memFollowed.set(List.copyOf(followed));
        Duration lastTtl = ttl.compareTo(Duration.ofHours(25)) < 0 ? Duration.ofHours(25) : ttl;
        try {
            redis.delete(List.of(KEY_SERIES_BACKOFF, KEY_PENDING_SEARCHES, KEY_PENDING_SERIES_INFO));
            redis.opsForValue().set(KEY_LAST_SERIES, now.toString(), lastTtl);
            redis.opsForValue().set(KEY_FOLLOWED_SERIES, mapper.writeValueAsString(followed), FOLLOWED_SERIES_TTL);
        } catch (Exception e) {
            log.warn("Redis unavailable while saving series discovery state: {}", e.getMessage());
        }
    }

    /** Records a discovery failure or partial failure while keeping previously followed series for 7 days. */
    public void markSeriesDiscoveryFailed(Duration backoff) {
        Instant until = clock.instant().plus(backoff);
        memSeriesBackoff.set(until);
        Duration safeTtl = backoff.compareTo(Duration.ofMinutes(1)) < 0 ? Duration.ofMinutes(1) : backoff;
        try {
            redis.opsForValue().set(KEY_SERIES_BACKOFF, until.toString(), safeTtl);
        } catch (Exception e) {
            log.warn("Redis unavailable while saving series discovery backoff: {}", e.getMessage());
        }
    }

    /** Saves retained followed series and the exact failed calls to retry after {@code backoff}. */
    public void savePartialSeriesDiscovery(List<SeriesSelector.SeriesSummary> retainedFollowed,
                                           Set<String> failedSearches,
                                           Set<String> failedSeriesInfo,
                                           Duration backoff) {
        Instant now = clock.instant();
        memLastSeries.set(now);
        memFollowed.set(List.copyOf(retainedFollowed));
        memPendingSearches.set(Set.copyOf(failedSearches));
        memPendingSeriesInfo.set(Set.copyOf(failedSeriesInfo));
        Instant until = now.plus(backoff);
        memSeriesBackoff.set(until);
        Duration safeTtl = backoff.compareTo(Duration.ofMinutes(1)) < 0 ? Duration.ofMinutes(1) : backoff;
        try {
            redis.opsForValue().set(KEY_LAST_SERIES, now.toString(), Duration.ofHours(25));
            redis.opsForValue().set(KEY_FOLLOWED_SERIES, mapper.writeValueAsString(retainedFollowed), FOLLOWED_SERIES_TTL);
            redis.opsForValue().set(KEY_PENDING_SEARCHES, mapper.writeValueAsString(failedSearches), FOLLOWED_SERIES_TTL);
            redis.opsForValue().set(KEY_PENDING_SERIES_INFO, mapper.writeValueAsString(failedSeriesInfo), FOLLOWED_SERIES_TTL);
            redis.opsForValue().set(KEY_SERIES_BACKOFF, until.toString(), safeTtl);
        } catch (Exception e) {
            log.warn("Redis unavailable while saving partial series discovery state: {}", e.getMessage());
        }
    }

    public Set<String> pendingSearches() {
        return readStringSet(KEY_PENDING_SEARCHES, memPendingSearches.get());
    }

    public Set<String> pendingSeriesInfo() {
        return readStringSet(KEY_PENDING_SERIES_INFO, memPendingSeriesInfo.get());
    }

    /** Directly sets the last series discovery timestamp (used by tests simulating prior-day discovery). */
    public void setLastSeriesDiscoveryAt(Instant when) {
        memLastSeries.set(when);
        try {
            redis.opsForValue().set(KEY_LAST_SERIES, when.toString(), Duration.ofHours(48));
        } catch (Exception ignored) { }
    }

    public void markCurrentMatchesDone(Duration ttl) {
        Instant now = clock.instant();
        memLastCurrent.set(now);
        memCurrentBackoff.set(null);
        Duration safeTtl = ttl.compareTo(Duration.ofMinutes(10)) < 0 ? Duration.ofMinutes(10) : ttl;
        try {
            redis.delete(KEY_CURRENT_BACKOFF);
            redis.opsForValue().set(KEY_LAST_CURRENT, now.toString(), safeTtl);
        } catch (Exception e) {
            log.warn("Redis unavailable while saving currentMatches timestamp: {}", e.getMessage());
        }
    }

    public void markCurrentMatchesFailed(Duration backoff) {
        Duration safe = backoff.compareTo(Duration.ofMinutes(30)) < 0 ? Duration.ofMinutes(30) : backoff;
        Instant until = clock.instant().plus(safe);
        memCurrentBackoff.set(until);
        try {
            redis.opsForValue().set(KEY_CURRENT_BACKOFF, until.toString(), safe);
        } catch (Exception e) {
            log.warn("Redis unavailable while saving currentMatches backoff: {}", e.getMessage());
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
        memSeriesBackoff.set(null);
        memCurrentBackoff.set(null);
        memFollowed.set(List.of());
        memPendingSearches.set(Set.of());
        memPendingSeriesInfo.set(Set.of());
        memScorecardCounts.clear();
        memScorecardCost.set(null);
        try {
            String day = LocalDate.now(clock.withZone(ZoneOffset.UTC)).toString();
            redis.delete(List.of(KEY_LAST_SERIES, KEY_LAST_CURRENT, KEY_LAST_CRICSCORE,
                    KEY_SERIES_BACKOFF, KEY_CURRENT_BACKOFF, KEY_FOLLOWED_SERIES,
                    KEY_PENDING_SEARCHES, KEY_PENDING_SERIES_INFO,
                    KEY_SCORECARD_COUNT_PREFIX + day, KEY_SCORECARD_AUTO_PREFIX + day, KEY_SCORECARD_COST));
        } catch (Exception ignored) { }
    }

    private boolean isBackedOff(String key, Instant memFallback) {
        Instant until = readInstant(key);
        if (until == null) until = memFallback;
        return until != null && clock.instant().isBefore(until);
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

    private Set<String> readStringSet(String key, Set<String> memFallback) {
        try {
            String raw = redis.opsForValue().get(key);
            if (raw != null && !raw.isBlank()) {
                return new LinkedHashSet<>(mapper.readValue(raw, new TypeReference<List<String>>() { }));
            }
        } catch (Exception e) {
            log.debug("Redis read skipped for {}: {}", key, e.getMessage());
        }
        return memFallback;
    }
}
