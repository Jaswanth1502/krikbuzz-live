package com.krikbuzz.integration.cricket;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Central, quota-aware poller.
 * <ul>
 *   <li>Daily: searches important series, selects top 10 overlapping [-7d, +14d], imports via /series_info.</li>
 *   <li>Every 6 hours: fetches /currentMatches (offset=0) to pick up other matches.</li>
 *   <li>Live-only: calls /cricScore ONLY while a followed match is live or about to start
 *       (skipping stale LIVE matches and overnight Test hours), throttling automatically when daily budget runs low
 *       and holding back 27 automatic requests when an India match starts later the same UTC day.</li>
 * </ul>
 * Sync timestamps, failure backoffs and followed series are cached in Redis so restarts do not repeat daily calls.
 */
@Service
public class CricketDataSyncService {

    private static final Logger log = LoggerFactory.getLogger(CricketDataSyncService.class);
    public static final int INDIA_MATCH_HOLD_BACK = 27;
    public static final Duration MIN_FAILURE_BACKOFF = Duration.ofMinutes(30);
    public static final Duration MIN_SCORE_DELAY_THRESHOLD = Duration.ofMinutes(20);
    private static final Duration TEST_PLAY_BEFORE = Duration.ofMinutes(30);
    private static final Duration TEST_PLAY_AFTER = Duration.ofHours(9);
    private static final int SECONDS_PER_DAY = 86_400;

    private final CricketDataProvider provider;
    private final ProviderMatchImporter importer;
    private final CricketDataProperties props;
    private final CricketDataSyncStateStore stateStore;
    private final ApiUsageService usage;
    private final MatchRepository matches;
    private final MatchEventStore store;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();

    public CricketDataSyncService(CricketDataProvider provider, ProviderMatchImporter importer,
                                  CricketDataProperties props, CricketDataSyncStateStore stateStore,
                                  ApiUsageService usage, MatchRepository matches,
                                  MatchEventStore store, Clock clock) {
        this.provider = provider;
        this.importer = importer;
        this.props = props;
        this.stateStore = stateStore;
        this.usage = usage;
        this.matches = matches;
        this.store = store;
        this.clock = clock;
    }

    /** True when a CRICKETDATA match is LIVE/PAUSED/INNINGS_BREAK past its expected maximum duration. */
    public static boolean isStaleLive(Match m, Instant now) {
        if (m.getScheduledStart() == null) return false;
        if (m.getStatus() != MatchStatus.LIVE
                && m.getStatus() != MatchStatus.PAUSED
                && m.getStatus() != MatchStatus.INNINGS_BREAK) {
            return false;
        }
        Duration age = Duration.between(m.getScheduledStart(), now);
        return age.compareTo(maxLiveDuration(m.getFormat())) > 0;
    }

    private static Duration maxLiveDuration(MatchFormat format) {
        if (format == null) return Duration.ofHours(6);
        return switch (format) {
            case ODI -> Duration.ofHours(11);
            case TEST -> Duration.ofDays(6);
            default -> Duration.ofHours(6);
        };
    }

    /**
     * For TEST matches, returns true only between 30 minutes before the daily UTC start time
     * (time-of-day of scheduledStart) and 9 hours after it, wrapping cleanly across midnight.
     */
    public static boolean isWithinTestPlayWindow(Match m, Instant now) {
        if (m.getFormat() != MatchFormat.TEST || m.getScheduledStart() == null) return true;
        int startSec = m.getScheduledStart().atOffset(ZoneOffset.UTC).toLocalTime().toSecondOfDay();
        int nowSec = now.atOffset(ZoneOffset.UTC).toLocalTime().toSecondOfDay();
        int diffSec = Math.floorMod(nowSec - startSec, SECONDS_PER_DAY);
        return diffSec <= TEST_PLAY_AFTER.toSeconds()
                || diffSec >= SECONDS_PER_DAY - TEST_PLAY_BEFORE.toSeconds();
    }

    /** True when home or away team is India (never matches West Indies). */
    public static boolean isIndiaMatch(Match m) {
        return isIndiaTeam(m.getHomeTeam() != null ? m.getHomeTeam().getName() : null)
                || isIndiaTeam(m.getAwayTeam() != null ? m.getAwayTeam().getName() : null);
    }

    private static boolean isIndiaTeam(String name) {
        if (name == null) return false;
        String n = name.trim().toLowerCase(Locale.ROOT);
        return n.equals("india") || n.startsWith("india ");
    }

    private Set<String> followedSeriesIds() {
        return stateStore.followedSeries().stream()
                .map(SeriesSelector.SeriesSummary::id)
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());
    }

    private boolean isMatchActiveForPolling(Match m, Instant now, Set<String> followedIds) {
        String seriesId = m.getTournament() != null ? m.getTournament().getExternalId() : null;
        if (seriesId == null || !followedIds.contains(seriesId)) {
            return false;
        }
        if (isStaleLive(m, now)) {
            return false;
        }
        if (m.getStatus() == MatchStatus.LIVE
                || m.getStatus() == MatchStatus.PAUSED
                || m.getStatus() == MatchStatus.INNINGS_BREAK) {
            return m.getFormat() != MatchFormat.TEST || isWithinTestPlayWindow(m, now);
        }
        if (m.getStatus() == MatchStatus.SCHEDULED && m.getScheduledStart() != null) {
            Instant start = m.getScheduledStart();
            if (m.getFormat() == MatchFormat.TEST) {
                return !now.isBefore(start.minus(TEST_PLAY_BEFORE))
                        && !now.isAfter(start.plus(Duration.ofDays(6)))
                        && isWithinTestPlayWindow(m, now);
            }
            Duration max = maxLiveDuration(m.getFormat());
            return !now.isBefore(start.minus(TEST_PLAY_BEFORE))
                    && !now.isAfter(start.plus(max));
        }
        return false;
    }

    /** Returns true only when at least one match in a followed series is actively live or imminent. */
    public boolean hasLiveOrImminentMatch() {
        Set<String> followedIds = followedSeriesIds();
        if (followedIds.isEmpty()) return false;
        Instant now = clock.instant();
        for (Match m : matches.findBySource(MatchSource.CRICKETDATA)) {
            if (isMatchActiveForPolling(m, now, followedIds)) return true;
        }
        return false;
    }

    /** True when an India match in our DB is scheduled later today (UTC) beyond the 30-minute imminent window. */
    public boolean hasIndiaMatchLaterToday() {
        Instant now = clock.instant();
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Instant imminentCutoff = now.plus(TEST_PLAY_BEFORE);
        for (Match m : matches.findBySource(MatchSource.CRICKETDATA)) {
            if (!isIndiaMatch(m) || m.getStatus() != MatchStatus.SCHEDULED || m.getScheduledStart() == null) {
                continue;
            }
            Instant start = m.getScheduledStart();
            if (start.atOffset(ZoneOffset.UTC).toLocalDate().equals(todayUtc) && start.isAfter(imminentCutoff)) {
                return true;
            }
        }
        return false;
    }

    /** True when an India match in a followed series is currently active for polling. */
    public boolean hasActiveIndiaMatch() {
        Set<String> followedIds = followedSeriesIds();
        if (followedIds.isEmpty()) return false;
        Instant now = clock.instant();
        for (Match m : matches.findBySource(MatchSource.CRICKETDATA)) {
            if (isIndiaMatch(m) && isMatchActiveForPolling(m, now, followedIds)) return true;
        }
        return false;
    }

    /**
     * Dynamically scales the /cricScore refresh interval as automatic daily budget runs low:
     * &gt;50% left = base interval, 20-50% left = 2x, &lt;20% left = 4x.
     * When an India match is actively live/imminent, keeps base interval while budget remains.
     * Returns null when no automatic budget remains (keeping the reserve intact).
     */
    public Duration effectiveScoreInterval() {
        int autoBudget = props.automaticBudget();
        if (autoBudget <= 0) return null;
        int remaining = usage.remaining(CricketDataClient.PROVIDER, autoBudget);
        if (remaining <= 0) return null;
        Duration base = props.pollInterval();
        if (hasActiveIndiaMatch()) {
            return base;
        }
        if (hasIndiaMatchLaterToday() && remaining <= INDIA_MATCH_HOLD_BACK) {
            return null;
        }
        double ratio = remaining / (double) autoBudget;
        if (ratio <= 0.20) return base.multipliedBy(4);
        if (ratio <= 0.50) return base.multipliedBy(2);
        return base;
    }

    /** Threshold (ms) after which a live score is considered delayed: max(20m, 2 * effectiveInterval). */
    public long scoreDelayThresholdMs() {
        Duration effective = effectiveScoreInterval();
        if (effective == null) {
            effective = props.pollInterval().multipliedBy(4);
        }
        Duration doubled = effective.multipliedBy(2);
        Duration threshold = doubled.compareTo(MIN_SCORE_DELAY_THRESHOLD) < 0 ? MIN_SCORE_DELAY_THRESHOLD : doubled;
        return threshold.toMillis();
    }

    /** Backoff until the next UTC midnight or 1 hour, whichever comes first. */
    Duration nextSeriesRetryBackoff() {
        Instant now = clock.instant();
        Instant nextMidnight = now.atOffset(ZoneOffset.UTC).toLocalDate().plusDays(1)
                .atStartOfDay().toInstant(ZoneOffset.UTC);
        Duration untilMidnight = Duration.between(now, nextMidnight);
        Duration oneHour = Duration.ofHours(1);
        Duration chosen = untilMidnight.compareTo(oneHour) < 0 ? untilMidnight : oneHour;
        return chosen.compareTo(Duration.ofSeconds(1)) < 0 ? Duration.ofSeconds(1) : chosen;
    }

    /**
     * Admin sync and scheduled poll entry point:
     * runs daily series discovery/import if due, /currentMatches if due, and /cricScore score refresh.
     * Failures in discovery or /currentMatches never block /cricScore.
     */
    public ProviderMatchImporter.ImportResult syncCurrentMatches(CricketProvider.RequestPriority priority) {
        if (!lock.tryLock()) {
            throw new CricketDataException(CricketDataException.Kind.RATE_LIMITED, "A sync is already running");
        }
        try {
            int received = 0, created = 0, updated = 0, skipped = 0;
            boolean isManual = priority == CricketProvider.RequestPriority.MANUAL;

            if (stateStore.isSeriesDiscoveryDue(props.seriesRefreshInterval())) {
                try {
                    var r = discoverAndImportSeries(priority);
                    received += r.received();
                    created += r.created();
                    updated += r.updated();
                    skipped += r.skipped();
                } catch (Exception e) {
                    log.warn("CricketData series discovery failed unexpectedly: {}", e.getMessage());
                    stateStore.markSeriesDiscoveryFailed(nextSeriesRetryBackoff());
                }
            }

            if (stateStore.isCurrentMatchesDue(props.currentMatchesRefreshInterval())) {
                boolean skipForIndia = !isManual && hasIndiaMatchLaterToday()
                        && usage.remaining(CricketDataClient.PROVIDER, props.automaticBudget()) <= INDIA_MATCH_HOLD_BACK;
                if (!skipForIndia) {
                    try {
                        var r = importer.importAll(provider.currentMatches(priority));
                        stateStore.markCurrentMatchesDone(props.currentMatchesRefreshInterval());
                        received += r.received();
                        created += r.created();
                        updated += r.updated();
                        skipped += r.skipped();
                    } catch (Exception e) {
                        log.warn("CricketData /currentMatches failed: {}", e.getMessage());
                        stateStore.markCurrentMatchesFailed(MIN_FAILURE_BACKOFF);
                    }
                }
            }

            if (isManual) {
                try {
                    var cs = refreshScoresFromCricScore(priority);
                    received += cs.received();
                    created += cs.created();
                    updated += cs.updated();
                    skipped += cs.skipped();
                } catch (Exception e) {
                    log.warn("CricketData /cricScore failed: {}", e.getMessage());
                } finally {
                    stateStore.markCricScoreDone(props.pollInterval());
                }
            } else if (hasLiveOrImminentMatch()) {
                Duration interval = effectiveScoreInterval();
                if (interval != null && stateStore.isCricScoreDue(interval)) {
                    try {
                        var cs = refreshScoresFromCricScore(priority);
                        received += cs.received();
                        created += cs.created();
                        updated += cs.updated();
                        skipped += cs.skipped();
                    } catch (Exception e) {
                        log.warn("CricketData /cricScore failed: {}", e.getMessage());
                    } finally {
                        stateStore.markCricScoreDone(interval);
                    }
                }
            }

            return new ProviderMatchImporter.ImportResult(received, created, updated, skipped);
        } finally {
            lock.unlock();
        }
    }

    /** Daily discovery: searches configured series, selects top N overlapping [-7d, +14d], imports /series_info. */
    ProviderMatchImporter.ImportResult discoverAndImportSeries(CricketProvider.RequestPriority priority) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate windowStart = today.minusDays(7);
        LocalDate windowEnd = today.plusDays(14);

        List<String> searches = props.seriesSearches() == null ? List.of() : props.seriesSearches();
        List<SeriesSelector.SeriesSummary> candidates = new ArrayList<>();
        int successes = 0;
        for (int i = 0; i < searches.size(); i++) {
            String query = searches.get(i);
            int maxPages = i < 2 ? 2 : 1;
            for (int page = 0; page < maxPages; page++) {
                try {
                    var res = provider.searchSeries(query, page * 25, priority);
                    successes++;
                    candidates.addAll(res.series());
                    if (res.totalRows() <= (page + 1) * 25) break;
                } catch (CricketDataException e) {
                    log.warn("CricketData /series search '{}' page {} failed: {} ({})", query, page, e.getMessage(), e.kind());
                    if (e.kind() == CricketDataException.Kind.QUOTA_EXHAUSTED
                            || e.kind() == CricketDataException.Kind.AUTH_FAILED) {
                        stateStore.markSeriesDiscoveryFailed(nextSeriesRetryBackoff());
                        return new ProviderMatchImporter.ImportResult(0, 0, 0, 0);
                    }
                    break;
                } catch (Exception e) {
                    log.warn("CricketData /series search '{}' page {} threw unexpected error: {}", query, page, e.getMessage());
                    break;
                }
            }
        }

        if (successes == 0 && !searches.isEmpty()) {
            stateStore.markSeriesDiscoveryFailed(nextSeriesRetryBackoff());
            return new ProviderMatchImporter.ImportResult(0, 0, 0, 0);
        }

        List<SeriesSelector.SeriesSummary> followed = SeriesSelector.selectTop(candidates, today, props.maxFollowedSeries());
        int received = 0, created = 0, updated = 0, skipped = 0;
        boolean quotaHit = false;
        for (SeriesSelector.SeriesSummary s : followed) {
            try {
                List<ProviderMatch> allInSeries = provider.seriesInfo(s.id(), s.name(), priority);
                List<ProviderMatch> inWindow = allInSeries.stream()
                        .filter(pm -> isInWindow(pm.startTime(), windowStart, windowEnd))
                        .toList();
                var r = importer.importAll(inWindow);
                received += r.received();
                created += r.created();
                updated += r.updated();
                skipped += r.skipped();
            } catch (CricketDataException e) {
                log.warn("CricketData /series_info failed for '{}' ({}): {} ({})", s.name(), s.id(), e.getMessage(), e.kind());
                if (e.kind() == CricketDataException.Kind.QUOTA_EXHAUSTED
                        || e.kind() == CricketDataException.Kind.AUTH_FAILED) {
                    quotaHit = true;
                    break;
                }
            } catch (Exception e) {
                log.warn("CricketData /series_info threw unexpected error for '{}' ({}): {}", s.name(), s.id(), e.getMessage());
            }
        }
        if (quotaHit) {
            stateStore.markSeriesDiscoveryFailed(nextSeriesRetryBackoff());
        } else {
            stateStore.markSeriesDiscoveryDone(followed, props.seriesRefreshInterval());
        }
        log.info("CricketData series discovery: followed={} imported={} created={} updated={} skipped={} quotaHit={}",
                followed.size(), received, created, updated, skipped, quotaHit);
        return new ProviderMatchImporter.ImportResult(received, created, updated, skipped);
    }

    /** Refreshes status and score of matches already in our database using a single /cricScore request. */
    ProviderMatchImporter.ImportResult refreshScoresFromCricScore(CricketProvider.RequestPriority priority) {
        List<CricScoreParser.CricScoreEntry> entries;
        try {
            entries = provider.cricScore(priority);
        } catch (CricketDataException e) {
            log.warn("CricketData /cricScore failed: {} ({})", e.getMessage(), e.kind());
            return new ProviderMatchImporter.ImportResult(0, 0, 0, 0);
        }

        Instant checkedAt = clock.instant();
        int received = 0, updated = 0;
        for (CricScoreParser.CricScoreEntry e : entries) {
            Match existing = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, e.externalId()).orElse(null);
            if (existing == null) continue;
            received++;
            ProviderMatch pm = new ProviderMatch(
                    CricketDataClient.PROVIDER,
                    e.externalId(),
                    null,
                    existing.getFormat(),
                    e.statusText(),
                    existing.getVenue(),
                    existing.getScheduledStart(),
                    List.of(existing.getHomeTeam().getName(), existing.getAwayTeam().getName()),
                    e.scores(),
                    e.started(),
                    e.ended(),
                    null, null, null,
                    existing.getTournament() != null ? existing.getTournament().getExternalId() : null,
                    existing.getTournament() != null ? existing.getTournament().getName() : e.seriesName(),
                    List.of()
            );
            var outcome = importer.importAll(List.of(pm));
            updated += outcome.updated();
            store.touchLastChecked(existing, checkedAt);
        }
        return new ProviderMatchImporter.ImportResult(received, 0, updated, 0);
    }

    /** Refreshes one match from {@code match_info}, which also carries toss and winner. Uses one manual call. */
    public ProviderMatchImporter.ImportResult syncMatch(String externalId) {
        ProviderMatch pm = provider.match(externalId, CricketProvider.RequestPriority.MANUAL)
                .orElseThrow(() -> new CricketDataException(CricketDataException.Kind.BAD_RESPONSE,
                        "CricketData returned no match for that id"));
        return importer.importAll(List.of(pm));
    }

    private static boolean isInWindow(Instant startTime, LocalDate windowStart, LocalDate windowEnd) {
        if (startTime == null) return true;
        LocalDate d = startTime.atOffset(ZoneOffset.UTC).toLocalDate();
        return !d.isBefore(windowStart) && !d.isAfter(windowEnd);
    }

    @Scheduled(initialDelayString = "${krikbuzz.cricketdata.poll-initial-delay:60s}",
            fixedDelayString = "${krikbuzz.cricketdata.scheduler-tick:1m}")
    void poll() {
        if (!props.pollingEnabled() || !props.isConfigured()) return;
        try {
            ProviderMatchImporter.ImportResult r = syncCurrentMatches(CricketProvider.RequestPriority.AUTOMATIC);
            if (r.received() > 0 || r.created() > 0 || r.updated() > 0) {
                log.info("CricketData poll: {}", r);
            }
        } catch (CricketDataException e) {
            log.warn("CricketData poll skipped: {} ({})", e.getMessage(), e.kind());
        }
    }
}
