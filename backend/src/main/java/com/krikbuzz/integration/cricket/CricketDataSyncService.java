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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Central, quota-aware poller.
 * <ul>
 *   <li>Once per UTC day (right after 00:00 UTC): searches important series, selects top 10 overlapping
 *       [-7d, +14d], imports via /series_info. Partial failures retain still-active followed series and retry
 *       only the failed calls after 1 hour.</li>
 *   <li>Every 6 hours: fetches /currentMatches (offset=0) to pick up other matches.</li>
 *   <li>Live-only: calls /cricScore ONLY while a followed match is live or about to start
 *       (skipping stale LIVE matches and overnight Test hours), throttling automatically when daily budget runs low.</li>
 *   <li>India protection: holds back 32 requests for an India T20 and 40 for an India ODI/Test day. Automatic
 *       discovery and /currentMatches never consume held-back India requests. While India is live, paces polling
 *       with max(base, timeLeft / (remaining - 2)) so 2 requests remain after expected end for the final result.</li>
 * </ul>
 */
@Service
public class CricketDataSyncService {

    private static final Logger log = LoggerFactory.getLogger(CricketDataSyncService.class);
    public static final int INDIA_T20_HOLD_BACK = 32;
    public static final int INDIA_ODI_TEST_HOLD_BACK = 40;
    public static final int INDIA_POST_END_RESERVE = 2;
    public static final Duration MIN_FAILURE_BACKOFF = Duration.ofMinutes(30);
    public static final Duration MIN_SCORE_DELAY_THRESHOLD = Duration.ofMinutes(20);
    private static final Duration TEST_PLAY_BEFORE = Duration.ofMinutes(30);
    private static final Duration TEST_PLAY_AFTER = Duration.ofHours(9);
    private static final Duration T20_EXPECTED_DURATION = Duration.ofMinutes(270); // 4.5h
    private static final Duration ODI_EXPECTED_DURATION = Duration.ofHours(9);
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

    /** Holdback size for a specific India match based on its format. */
    public static int holdBackForIndiaMatch(Match m) {
        if (m.getFormat() == MatchFormat.ODI || m.getFormat() == MatchFormat.TEST) {
            return INDIA_ODI_TEST_HOLD_BACK;
        }
        return INDIA_T20_HOLD_BACK;
    }

    /** Expected end time of a match (for Test, 9 hours after the current day's start time). */
    public static Instant expectedEnd(Match m, Instant now) {
        if (m.getScheduledStart() == null) return null;
        if (m.getFormat() == MatchFormat.TEST) {
            int startSec = m.getScheduledStart().atOffset(ZoneOffset.UTC).toLocalTime().toSecondOfDay();
            int nowSec = now.atOffset(ZoneOffset.UTC).toLocalTime().toSecondOfDay();
            int diffSec = Math.floorMod(nowSec - startSec, SECONDS_PER_DAY);
            Instant dayStart = now.minusSeconds(diffSec);
            return dayStart.plus(TEST_PLAY_AFTER);
        }
        if (m.getFormat() == MatchFormat.ODI) {
            return m.getScheduledStart().plus(ODI_EXPECTED_DURATION);
        }
        return m.getScheduledStart().plus(T20_EXPECTED_DURATION);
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

    /** Highest holdback required by any India match scheduled later today (UTC), or 0 if none. */
    public int indiaLaterTodayHoldBack() {
        Instant now = clock.instant();
        LocalDate todayUtc = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Instant imminentCutoff = now.plus(TEST_PLAY_BEFORE);
        int holdBack = 0;
        for (Match m : matches.findBySource(MatchSource.CRICKETDATA)) {
            if (!isIndiaMatch(m) || m.getStatus() != MatchStatus.SCHEDULED || m.getScheduledStart() == null) {
                continue;
            }
            Instant start = m.getScheduledStart();
            if (start.atOffset(ZoneOffset.UTC).toLocalDate().equals(todayUtc) && start.isAfter(imminentCutoff)) {
                holdBack = Math.max(holdBack, holdBackForIndiaMatch(m));
            }
        }
        return holdBack;
    }

    /** True when an India match in our DB is scheduled later today (UTC) beyond the 30-minute imminent window. */
    public boolean hasIndiaMatchLaterToday() {
        return indiaLaterTodayHoldBack() > 0;
    }

    /** Returns the active India match in a followed series, if any. */
    private Match activeIndiaMatch() {
        Set<String> followedIds = followedSeriesIds();
        if (followedIds.isEmpty()) return null;
        Instant now = clock.instant();
        for (Match m : matches.findBySource(MatchSource.CRICKETDATA)) {
            if (isIndiaMatch(m) && isMatchActiveForPolling(m, now, followedIds)) {
                return m;
            }
        }
        return null;
    }

    public boolean hasActiveIndiaMatch() {
        return activeIndiaMatch() != null;
    }

    /**
     * Reserve that automatic discovery and /currentMatches must never spend:
     * - Before an India match starts today: its format holdback (32 T20 / 40 ODI or Test).
     * - While an India match is active: its format holdback (so discovery/currentMatches never starve it).
     */
    private int indiaProtectedRequests() {
        Match active = activeIndiaMatch();
        int activeHold = active != null ? holdBackForIndiaMatch(active) : 0;
        return Math.max(activeHold, indiaLaterTodayHoldBack());
    }

    /**
     * Dynamically scales the /cricScore refresh interval:
     * - While India is active: {@code max(base, timeLeftUntilExpectedEnd / (remaining - 2))},
     *   keeping the last 2 automatic requests for after expected end so the final result is saved.
     * - While non-India matches are active: holds back 32 (T20) or 40 (ODI/Test) if India starts later today,
     *   and scales 1x (&gt;50%), 2x (20-50%), 4x (&lt;20%) as budget runs low.
     * - Returns null when no usable automatic budget remains.
     */
    public Duration effectiveScoreInterval() {
        int autoBudget = props.automaticBudget();
        if (autoBudget <= 0) return null;
        int remaining = usage.remaining(CricketDataClient.PROVIDER, autoBudget);
        if (remaining <= 0) return null;
        Duration base = props.pollInterval();

        Match india = activeIndiaMatch();
        if (india != null) {
            Instant now = clock.instant();
            Instant end = expectedEnd(india, now);
            if (end == null || !now.isBefore(end)) {
                // Past expected end: spend the reserved final 2 requests at base interval to capture the result
                return base;
            }
            int usable = remaining - INDIA_POST_END_RESERVE;
            if (usable <= 0) return null;
            Duration timeLeft = Duration.between(now, end);
            long pacedMillis = (long) Math.ceil(timeLeft.toMillis() / (double) usable);
            Duration paced = Duration.ofMillis(pacedMillis);
            return paced.compareTo(base) > 0 ? paced : base;
        }

        int laterHoldBack = indiaLaterTodayHoldBack();
        if (laterHoldBack > 0 && remaining <= laterHoldBack) {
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
     * runs UTC-day series discovery/import if due, /currentMatches if due, and /cricScore score refresh.
     * Failures in discovery or /currentMatches never block /cricScore.
     */
    public ProviderMatchImporter.ImportResult syncCurrentMatches(CricketProvider.RequestPriority priority) {
        if (!lock.tryLock()) {
            throw new CricketDataException(CricketDataException.Kind.RATE_LIMITED, "A sync is already running");
        }
        try {
            int received = 0, created = 0, updated = 0, skipped = 0;
            boolean isManual = priority == CricketProvider.RequestPriority.MANUAL;
            int protectedForIndia = isManual ? 0 : indiaProtectedRequests();

            if (stateStore.isSeriesDiscoveryDue(props.seriesRefreshInterval())) {
                int remaining = usage.remaining(CricketDataClient.PROVIDER, props.automaticBudget());
                if (isManual || remaining > protectedForIndia) {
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
            }

            if (stateStore.isCurrentMatchesDue(props.currentMatchesRefreshInterval())) {
                int remaining = usage.remaining(CricketDataClient.PROVIDER, props.automaticBudget());
                int protect = isManual ? 0 : indiaProtectedRequests();
                if (isManual || remaining > protect) {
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

    /**
     * Daily discovery (once per UTC day, or partial retry of only failed calls after 1 hour).
     * Automatic discovery never consumes requests held back for an India match.
     */
    ProviderMatchImporter.ImportResult discoverAndImportSeries(CricketProvider.RequestPriority priority) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        LocalDate windowStart = today.minusDays(7);
        LocalDate windowEnd = today.plusDays(14);
        boolean isAutomatic = priority == CricketProvider.RequestPriority.AUTOMATIC;
        int protectedForIndia = isAutomatic ? indiaProtectedRequests() : 0;

        Set<String> prevPendingSearches = stateStore.pendingSearches();
        Set<String> prevPendingInfo = stateStore.pendingSeriesInfo();
        boolean isPartialRetry = !prevPendingSearches.isEmpty() || !prevPendingInfo.isEmpty();

        List<SeriesSelector.SeriesSummary> retained = retainActiveFollowed(stateStore.followedSeries(), windowStart);
        List<SeriesSelector.SeriesSummary> candidates = new ArrayList<>();
        Set<String> failedSearches = new LinkedHashSet<>();
        Set<String> failedInfo = new LinkedHashSet<>();
        boolean quotaOrAuthHit = false;
        int searchSuccesses = 0;

        if (!isPartialRetry) {
            List<String> searches = props.seriesSearches() == null ? List.of() : props.seriesSearches();
            for (int i = 0; i < searches.size(); i++) {
                String query = searches.get(i);
                int maxPages = i < 2 ? 2 : 1;
                for (int page = 0; page < maxPages; page++) {
                    int offset = page * 25;
                    if (isAutomatic && usage.remaining(CricketDataClient.PROVIDER, props.automaticBudget()) <= protectedForIndia) {
                        failedSearches.add(searchKey(query, offset));
                        quotaOrAuthHit = true;
                        break;
                    }
                    try {
                        var res = provider.searchSeries(query, offset, priority);
                        searchSuccesses++;
                        candidates.addAll(res.series());
                        if (res.totalRows() <= (page + 1) * 25) break;
                    } catch (CricketDataException e) {
                        log.warn("CricketData /series search '{}' page {} failed: {} ({})", query, page, e.getMessage(), e.kind());
                        failedSearches.add(searchKey(query, offset));
                        if (e.kind() == CricketDataException.Kind.QUOTA_EXHAUSTED
                                || e.kind() == CricketDataException.Kind.AUTH_FAILED) {
                            quotaOrAuthHit = true;
                            break;
                        }
                        break;
                    } catch (Exception e) {
                        log.warn("CricketData /series search '{}' page {} threw unexpected error: {}", query, page, e.getMessage());
                        failedSearches.add(searchKey(query, offset));
                        break;
                    }
                }
                if (quotaOrAuthHit) break;
            }
        } else {
            for (String key : prevPendingSearches) {
                if (isAutomatic && usage.remaining(CricketDataClient.PROVIDER, props.automaticBudget()) <= protectedForIndia) {
                    failedSearches.add(key);
                    quotaOrAuthHit = true;
                    continue;
                }
                String[] parts = key.split("\\|", 2);
                String query = parts[0];
                int offset = parts.length > 1 ? parseOffset(parts[1]) : 0;
                try {
                    var res = provider.searchSeries(query, offset, priority);
                    searchSuccesses++;
                    candidates.addAll(res.series());
                } catch (Exception e) {
                    log.warn("CricketData retry /series search '{}' offset {} failed: {}", query, offset, e.getMessage());
                    failedSearches.add(key);
                    if (e instanceof CricketDataException ce
                            && (ce.kind() == CricketDataException.Kind.QUOTA_EXHAUSTED
                            || ce.kind() == CricketDataException.Kind.AUTH_FAILED)) {
                        quotaOrAuthHit = true;
                    }
                }
            }
        }

        if (!isPartialRetry && searchSuccesses == 0 && !failedSearches.isEmpty()) {
            stateStore.markSeriesDiscoveryFailed(nextSeriesRetryBackoff());
            return new ProviderMatchImporter.ImportResult(0, 0, 0, 0);
        }

        // Merge newly discovered candidates with retained followed series
        Map<String, SeriesSelector.SeriesSummary> mergedById = new LinkedHashMap<>();
        for (SeriesSelector.SeriesSummary s : retained) {
            mergedById.put(s.id(), s);
        }
        List<SeriesSelector.SeriesSummary> newlySelected = SeriesSelector.selectTop(candidates, today, props.maxFollowedSeries());
        for (SeriesSelector.SeriesSummary s : newlySelected) {
            mergedById.put(s.id(), s);
        }

        List<SeriesSelector.SeriesSummary> toFetchInfo = new ArrayList<>();
        if (isPartialRetry && !prevPendingInfo.isEmpty()) {
            for (String entry : prevPendingInfo) {
                String[] parts = entry.split("\\|", 2);
                String id = parts[0];
                String name = parts.length > 1 ? parts[1] : id;
                SeriesSelector.SeriesSummary match = mergedById.get(id);
                toFetchInfo.add(match != null ? match : SeriesSelector.summary(id, name, null, null, today));
            }
            // Also fetch newly discovered series from retried searches
            for (SeriesSelector.SeriesSummary s : newlySelected) {
                if (toFetchInfo.stream().noneMatch(x -> x.id().equals(s.id()))) {
                    toFetchInfo.add(s);
                }
            }
        } else {
            toFetchInfo.addAll(newlySelected);
        }

        int received = 0, created = 0, updated = 0, skipped = 0;
        for (SeriesSelector.SeriesSummary s : toFetchInfo) {
            if (isAutomatic && usage.remaining(CricketDataClient.PROVIDER, props.automaticBudget()) <= protectedForIndia) {
                failedInfo.add(infoKey(s.id(), s.name()));
                quotaOrAuthHit = true;
                continue;
            }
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
                failedInfo.add(infoKey(s.id(), s.name()));
                if (e.kind() == CricketDataException.Kind.QUOTA_EXHAUSTED
                        || e.kind() == CricketDataException.Kind.AUTH_FAILED) {
                    quotaOrAuthHit = true;
                }
            } catch (Exception e) {
                log.warn("CricketData /series_info threw unexpected error for '{}' ({}): {}", s.name(), s.id(), e.getMessage());
                failedInfo.add(infoKey(s.id(), s.name()));
            }
        }

        List<SeriesSelector.SeriesSummary> finalFollowed = SeriesSelector.selectTop(
                new ArrayList<>(mergedById.values()), today, props.maxFollowedSeries());
        if (finalFollowed.isEmpty() && !retained.isEmpty()) {
            finalFollowed = retained;
        }

        if (!failedSearches.isEmpty() || !failedInfo.isEmpty() || quotaOrAuthHit) {
            stateStore.savePartialSeriesDiscovery(finalFollowed, failedSearches, failedInfo, nextSeriesRetryBackoff());
        } else {
            stateStore.markSeriesDiscoveryDone(finalFollowed, props.seriesRefreshInterval());
        }

        log.info("CricketData series discovery: followed={} imported={} created={} updated={} skipped={} failedSearches={} failedInfo={}",
                finalFollowed.size(), received, created, updated, skipped, failedSearches.size(), failedInfo.size());
        return new ProviderMatchImporter.ImportResult(received, created, updated, skipped);
    }

    private static List<SeriesSelector.SeriesSummary> retainActiveFollowed(
            List<SeriesSelector.SeriesSummary> previous, LocalDate windowStart) {
        if (previous == null || previous.isEmpty()) return List.of();
        return previous.stream()
                .filter(s -> s.endDate() == null || !s.endDate().isBefore(windowStart))
                .toList();
    }

    private static String searchKey(String query, int offset) {
        return query + "|" + offset;
    }

    private static String infoKey(String id, String name) {
        return id + "|" + (name == null ? id : name);
    }

    private static int parseOffset(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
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
