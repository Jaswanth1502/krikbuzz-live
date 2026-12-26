package com.krikbuzz.integration.cricket;

import com.krikbuzz.match.Match;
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
import java.util.concurrent.locks.ReentrantLock;

/**
 * Central, quota-aware poller.
 * <ul>
 *   <li>Daily: searches important series, selects top 10 overlapping [-7d, +14d], imports via /series_info.</li>
 *   <li>Every 6 hours: fetches /currentMatches (offset=0) to pick up other matches.</li>
 *   <li>Live-only: calls /cricScore ONLY while a followed match is live or about to start
 *       (within [now - 6h, now + 30m]), throttling automatically when daily budget runs low.</li>
 * </ul>
 * Sync timestamps and followed series are cached in Redis so restarts do not repeat daily calls.
 */
@Service
public class CricketDataSyncService {

    private static final Logger log = LoggerFactory.getLogger(CricketDataSyncService.class);

    private final CricketDataProvider provider;
    private final ProviderMatchImporter importer;
    private final CricketDataProperties props;
    private final CricketDataSyncStateStore stateStore;
    private final ApiUsageService usage;
    private final MatchRepository matches;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();

    public CricketDataSyncService(CricketDataProvider provider, ProviderMatchImporter importer,
                                  CricketDataProperties props, CricketDataSyncStateStore stateStore,
                                  ApiUsageService usage, MatchRepository matches, Clock clock) {
        this.provider = provider;
        this.importer = importer;
        this.props = props;
        this.stateStore = stateStore;
        this.usage = usage;
        this.matches = matches;
        this.clock = clock;
    }

    /** Returns true only when at least one CRICKETDATA match is live/paused/in-break or starting soon. */
    public boolean hasLiveOrImminentMatch() {
        Instant now = clock.instant();
        Instant windowStart = now.minus(Duration.ofHours(6));
        Instant windowEnd = now.plus(Duration.ofMinutes(30));
        for (Match m : matches.findBySource(MatchSource.CRICKETDATA)) {
            if (m.getStatus() == MatchStatus.LIVE
                    || m.getStatus() == MatchStatus.PAUSED
                    || m.getStatus() == MatchStatus.INNINGS_BREAK) {
                return true;
            }
            if (m.getStatus() == MatchStatus.SCHEDULED && m.getScheduledStart() != null) {
                Instant start = m.getScheduledStart();
                if (!start.isBefore(windowStart) && !start.isAfter(windowEnd)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Dynamically scales the /cricScore refresh interval as automatic daily budget runs low:
     * &gt;50% left = base interval, 20-50% left = 2x, &lt;20% left = 4x.
     * Returns null when no automatic budget remains (keeping the reserve intact).
     */
    public Duration effectiveScoreInterval() {
        int autoBudget = props.automaticBudget();
        if (autoBudget <= 0) return null;
        int remaining = usage.remaining(CricketDataClient.PROVIDER, autoBudget);
        if (remaining <= 0) return null;
        double ratio = remaining / (double) autoBudget;
        Duration base = props.pollInterval();
        if (ratio <= 0.20) return base.multipliedBy(4);
        if (ratio <= 0.50) return base.multipliedBy(2);
        return base;
    }

    /**
     * Admin sync and scheduled poll entry point:
     * runs daily series discovery/import if due, /currentMatches if due, and /cricScore score refresh.
     */
    public ProviderMatchImporter.ImportResult syncCurrentMatches(CricketProvider.RequestPriority priority) {
        if (!lock.tryLock()) {
            throw new CricketDataException(CricketDataException.Kind.RATE_LIMITED, "A sync is already running");
        }
        try {
            int received = 0, created = 0, updated = 0, skipped = 0;

            if (stateStore.isSeriesDiscoveryDue(props.seriesRefreshInterval())) {
                var r = discoverAndImportSeries(priority);
                received += r.received();
                created += r.created();
                updated += r.updated();
                skipped += r.skipped();
            }

            if (stateStore.isCurrentMatchesDue(props.currentMatchesRefreshInterval())) {
                var r = importer.importAll(provider.currentMatches(priority));
                stateStore.markCurrentMatchesDone(props.currentMatchesRefreshInterval());
                received += r.received();
                created += r.created();
                updated += r.updated();
                skipped += r.skipped();
            }

            boolean isManual = priority == CricketProvider.RequestPriority.MANUAL;
            if (isManual) {
                var cs = refreshScoresFromCricScore(priority);
                stateStore.markCricScoreDone(props.pollInterval());
                received += cs.received();
                created += cs.created();
                updated += cs.updated();
                skipped += cs.skipped();
            } else if (hasLiveOrImminentMatch()) {
                Duration interval = effectiveScoreInterval();
                if (interval != null && stateStore.isCricScoreDue(interval)) {
                    var cs = refreshScoresFromCricScore(priority);
                    stateStore.markCricScoreDone(interval);
                    received += cs.received();
                    created += cs.created();
                    updated += cs.updated();
                    skipped += cs.skipped();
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
        for (int i = 0; i < searches.size(); i++) {
            String query = searches.get(i);
            int maxPages = i < 2 ? 2 : 1;
            for (int page = 0; page < maxPages; page++) {
                try {
                    var res = provider.searchSeries(query, page * 25, priority);
                    candidates.addAll(res.series());
                    if (res.totalRows() <= (page + 1) * 25) break;
                } catch (CricketDataException e) {
                    log.warn("CricketData /series search '{}' page {} failed: {} ({})", query, page, e.getMessage(), e.kind());
                    if (e.kind() == CricketDataException.Kind.QUOTA_EXHAUSTED
                            || e.kind() == CricketDataException.Kind.AUTH_FAILED) {
                        stateStore.markSeriesDiscoveryDone(List.of(), props.seriesRefreshInterval());
                        return new ProviderMatchImporter.ImportResult(0, 0, 0, 0);
                    }
                    break;
                }
            }
        }

        List<SeriesSelector.SeriesSummary> followed = SeriesSelector.selectTop(candidates, today, props.maxFollowedSeries());
        int received = 0, created = 0, updated = 0, skipped = 0;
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
                    break;
                }
            }
        }
        stateStore.markSeriesDiscoveryDone(followed, props.seriesRefreshInterval());
        log.info("CricketData series discovery: followed={} imported={} created={} updated={} skipped={}",
                followed.size(), received, created, updated, skipped);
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
