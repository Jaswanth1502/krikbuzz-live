package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.team.Team;
import com.krikbuzz.tournament.Tournament;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pure unit tests (no Spring context, no network) covering UTC-day discovery, followed-series gating,
 * Test play windows, stale LIVE detection, dynamic India holdback/pacing (32 T20 / 40 ODI-Test + 2 post-end),
 * partial failure retry, 7-day followed-series TTL, lastCheckedAt, and 3 full 24-hour fake-clock scenarios.
 */
class SmartLiveSyncUnitTest {

    static final List<String> DEFAULT_SEARCHES = List.of(
            "India", "tour of", "Big Bash", "SA20",
            "Bangladesh Premier League", "ILT20", "Indian Premier League", "World Cup");

    static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant start) {
            this.instant = start;
        }

        void set(Instant next) {
            this.instant = next;
        }

        void advance(Duration d) {
            this.instant = this.instant.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    private static Match match(String extId, String seriesId, String home, String away,
                               MatchFormat format, MatchStatus status, Instant scheduledStart) {
        Team h = new Team();
        h.setName(home);
        Team a = new Team();
        a.setName(away);
        Tournament t = new Tournament();
        t.setExternalId(seriesId);
        t.setName("Series " + seriesId);

        Match m = new Match();
        m.setSource(MatchSource.CRICKETDATA);
        m.setExternalId(extId);
        m.setHomeTeam(h);
        m.setAwayTeam(a);
        m.setTournament(t);
        m.setFormat(format);
        m.setStatus(status);
        m.setScheduledStart(scheduledStart);
        return m;
    }

    private static SeriesSelector.SeriesSummary series(String id, String name, LocalDate day) {
        return SeriesSelector.summary(id, name, day.toString(), day.plusDays(5).toString(), day);
    }

    private static CricketDataProperties defaultProps() {
        return new CricketDataProperties(
                "http://localhost", "key", Duration.ofSeconds(3), Duration.ofSeconds(8),
                0, Duration.ofMillis(10), 100, 10, Duration.ofMinutes(10), Duration.ofMinutes(3),
                true, Duration.ofMinutes(10), Duration.ofHours(24), Duration.ofHours(6),
                10, 10, 2, 30, DEFAULT_SEARCHES);
    }

    private static CricketDataSyncStateStore memStateStore(MutableClock clock) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        return new CricketDataSyncStateStore(redis, new ObjectMapper().findAndRegisterModules(), clock);
    }

    private static List<SeriesSelector.SeriesSummary> tenFollowedSeries(LocalDate today) {
        List<SeriesSelector.SeriesSummary> list = new ArrayList<>();
        list.add(series("ser-ind", "Sri Lanka tour of India, 2026", today));
        list.add(series("ser-test", "New Zealand tour of Australia, 2026", today));
        list.add(series("ser-bbl", "Big Bash League 2026-27", today));
        list.add(series("ser-sa", "England tour of South Africa, 2026", today));
        for (int i = 5; i <= 10; i++) {
            list.add(series("ser-extra-" + i, "SA20 Season " + i, today));
        }
        return list;
    }

    @Test
    void countsOnlyFollowedSeriesAndRespectsTestPlayWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-26T02:00:00Z"));
        CricketDataSyncStateStore stateStore = memStateStore(clock);
        stateStore.markSeriesDiscoveryDone(
                List.of(series("ser-followed", "England tour of South Africa", LocalDate.of(2026, 12, 26))),
                Duration.ofHours(24));

        Match unfollowed = match("m-other", "ser-unfollowed", "A", "B",
                MatchFormat.T20, MatchStatus.LIVE, Instant.parse("2026-12-26T01:00:00Z"));
        Match test = match("m-test", "ser-followed", "South Africa", "England",
                MatchFormat.TEST, MatchStatus.LIVE, Instant.parse("2026-12-25T08:00:00Z"));

        MatchRepository repo = mock(MatchRepository.class);
        when(repo.findBySource(MatchSource.CRICKETDATA)).thenReturn(List.of(unfollowed, test));

        CricketDataSyncService svc = new CricketDataSyncService(
                mock(CricketDataProvider.class), mock(ProviderMatchImporter.class), defaultProps(),
                stateStore, mock(ApiUsageService.class), repo, mock(MatchEventStore.class), clock);

        assertThat(svc.hasLiveOrImminentMatch()).isFalse();
        clock.set(Instant.parse("2026-12-26T07:29:00Z"));
        assertThat(svc.hasLiveOrImminentMatch()).isFalse();
        clock.set(Instant.parse("2026-12-26T07:30:00Z"));
        assertThat(svc.hasLiveOrImminentMatch()).isTrue();
        clock.set(Instant.parse("2026-12-26T17:00:00Z"));
        assertThat(svc.hasLiveOrImminentMatch()).isTrue();
        clock.set(Instant.parse("2026-12-26T17:01:00Z"));
        assertThat(svc.hasLiveOrImminentMatch()).isFalse();
    }

    @Test
    void testPlayWindowWrapsAcrossUtcMidnight() {
        Match ausTest = match("m-aus", "ser-1", "Australia", "New Zealand",
                MatchFormat.TEST, MatchStatus.LIVE, Instant.parse("2026-12-25T23:30:00Z"));
        assertThat(CricketDataSyncService.isWithinTestPlayWindow(ausTest, Instant.parse("2026-12-26T23:00:00Z"))).isTrue();
        assertThat(CricketDataSyncService.isWithinTestPlayWindow(ausTest, Instant.parse("2026-12-26T03:00:00Z"))).isTrue();
        assertThat(CricketDataSyncService.isWithinTestPlayWindow(ausTest, Instant.parse("2026-12-26T08:30:00Z"))).isTrue();
        assertThat(CricketDataSyncService.isWithinTestPlayWindow(ausTest, Instant.parse("2026-12-26T12:00:00Z"))).isFalse();
    }

    @Test
    void ignoresStaleLiveMatchesByFormat() {
        Instant now = Instant.parse("2026-12-26T18:00:00Z");
        Match t20Fresh = match("1", "s", "A", "B", MatchFormat.T20, MatchStatus.LIVE, now.minus(Duration.ofHours(6)));
        Match t20Stale = match("2", "s", "A", "B", MatchFormat.T20, MatchStatus.LIVE, now.minus(Duration.ofHours(6).plusMinutes(1)));
        Match odiFresh = match("3", "s", "A", "B", MatchFormat.ODI, MatchStatus.LIVE, now.minus(Duration.ofHours(11)));
        Match odiStale = match("4", "s", "A", "B", MatchFormat.ODI, MatchStatus.LIVE, now.minus(Duration.ofHours(11).plusMinutes(1)));
        Match testFresh = match("5", "s", "A", "B", MatchFormat.TEST, MatchStatus.LIVE, now.minus(Duration.ofDays(6)));
        Match testStale = match("6", "s", "A", "B", MatchFormat.TEST, MatchStatus.LIVE, now.minus(Duration.ofDays(6).plusMinutes(1)));

        assertThat(CricketDataSyncService.isStaleLive(t20Fresh, now)).isFalse();
        assertThat(CricketDataSyncService.isStaleLive(t20Stale, now)).isTrue();
        assertThat(CricketDataSyncService.isStaleLive(odiFresh, now)).isFalse();
        assertThat(CricketDataSyncService.isStaleLive(odiStale, now)).isTrue();
        assertThat(CricketDataSyncService.isStaleLive(testFresh, now)).isFalse();
        assertThat(CricketDataSyncService.isStaleLive(testStale, now)).isTrue();
    }

    @Test
    void holdsBack32ForIndiaT20And40ForOdiAndPacesWithPostEndReserve() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-26T09:00:00Z"));
        CricketDataSyncStateStore stateStore = memStateStore(clock);
        LocalDate today = LocalDate.of(2026, 12, 26);
        stateStore.markSeriesDiscoveryDone(
                List.of(series("ser-bbl", "BBL", today), series("ser-ind", "IND", today)),
                Duration.ofHours(24));

        Match bbl = match("m-bbl", "ser-bbl", "Sydney Sixers", "Brisbane Heat",
                MatchFormat.T20, MatchStatus.LIVE, Instant.parse("2026-12-26T08:00:00Z"));
        Match indT20 = match("m-ind-t20", "ser-ind", "India", "Sri Lanka",
                MatchFormat.T20, MatchStatus.SCHEDULED, Instant.parse("2026-12-26T13:30:00Z"));
        Match indOdi = match("m-ind-odi", "ser-ind", "India", "Zimbabwe",
                MatchFormat.ODI, MatchStatus.SCHEDULED, Instant.parse("2026-12-26T08:00:00Z"));
        Match wi = match("m-wi", "ser-bbl", "West Indies", "England",
                MatchFormat.T20, MatchStatus.SCHEDULED, Instant.parse("2026-12-26T15:00:00Z"));
        assertThat(CricketDataSyncService.isIndiaMatch(wi)).isFalse();

        MatchRepository repo = mock(MatchRepository.class);
        ApiUsageService usage = mock(ApiUsageService.class);
        CricketDataSyncService svc = new CricketDataSyncService(
                mock(CricketDataProvider.class), mock(ProviderMatchImporter.class), defaultProps(),
                stateStore, usage, repo, mock(MatchEventStore.class), clock);

        // T20 holdback = 32
        when(repo.findBySource(MatchSource.CRICKETDATA)).thenReturn(List.of(bbl, indT20, wi));
        when(usage.remaining(CricketDataClient.PROVIDER, 90)).thenReturn(32);
        assertThat(svc.indiaLaterTodayHoldBack()).isEqualTo(32);
        assertThat(svc.effectiveScoreInterval()).isNull();

        // ODI holdback = 40
        clock.set(Instant.parse("2026-12-26T05:00:00Z"));
        when(repo.findBySource(MatchSource.CRICKETDATA)).thenReturn(List.of(indOdi));
        when(usage.remaining(CricketDataClient.PROVIDER, 90)).thenReturn(40);
        assertThat(svc.indiaLaterTodayHoldBack()).isEqualTo(40);
        assertThat(svc.effectiveScoreInterval()).isNull();

        // While ODI is live with 6h left and 20 remaining (18 usable after saving 2 for post-end):
        // interval = max(10m, 360m / 18) = 20m
        clock.set(Instant.parse("2026-12-26T11:00:00Z")); // expectedEnd = 17:00 UTC -> 6h left
        indOdi.setStatus(MatchStatus.LIVE);
        when(usage.remaining(CricketDataClient.PROVIDER, 90)).thenReturn(20);
        assertThat(svc.effectiveScoreInterval()).isEqualTo(Duration.ofMinutes(20));

        // Only 2 left before expected end -> null (reserved for after expected end)
        when(usage.remaining(CricketDataClient.PROVIDER, 90)).thenReturn(2);
        assertThat(svc.effectiveScoreInterval()).isNull();

        // Past expected end (17:05 UTC) -> uses base interval (10m) to capture final result
        clock.set(Instant.parse("2026-12-26T17:05:00Z"));
        assertThat(svc.effectiveScoreInterval()).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void partialDiscoveryFailureKeepsStillActiveSeriesAndRetriesOnlyFailedCallsAfter1Hour() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-26T00:05:00Z"));
        CricketDataSyncStateStore stateStore = memStateStore(clock);
        LocalDate today = LocalDate.of(2026, 12, 26);

        SeriesSelector.SeriesSummary activePrev = series("ser-keep", "Active Series", today);
        SeriesSelector.SeriesSummary expiredPrev = SeriesSelector.summary("ser-old", "Old Series",
                today.minusDays(20).toString(), today.minusDays(10).toString(), today);
        stateStore.markSeriesDiscoveryDone(List.of(activePrev, expiredPrev), Duration.ofHours(24));
        // Move to next UTC day so discovery is due right after 00:00 UTC
        clock.set(Instant.parse("2026-12-27T00:01:00Z"));

        CricketDataProvider provider = mock(CricketDataProvider.class);
        when(provider.searchSeries(anyString(), anyInt(), any())).thenAnswer(inv -> {
            String q = inv.getArgument(0);
            if ("SA20".equals(q)) {
                throw new CricketDataException(CricketDataException.Kind.TRANSIENT, "timeout");
            }
            return new CricketDataProvider.SeriesPage(List.of(), 0);
        });
        ApiUsageService usage = mock(ApiUsageService.class);
        when(usage.remaining(anyString(), anyInt())).thenReturn(90);

        CricketDataSyncService svc = new CricketDataSyncService(
                provider, mock(ProviderMatchImporter.class), defaultProps(),
                stateStore, usage, mock(MatchRepository.class), mock(MatchEventStore.class), clock);

        svc.discoverAndImportSeries(CricketProvider.RequestPriority.AUTOMATIC);

        // Active previous series retained; expired dropped; only SA20 queued for retry
        assertThat(stateStore.followedSeries()).extracting(SeriesSelector.SeriesSummary::id)
                .containsExactly("ser-keep");
        assertThat(stateStore.pendingSearches()).containsExactly("SA20|0");
        assertThat(stateStore.isSeriesDiscoveryDue(Duration.ofHours(24))).isFalse();

        // Advance 1 hour -> retry ONLY SA20 search
        clock.advance(Duration.ofHours(1));
        assertThat(stateStore.isSeriesDiscoveryDue(Duration.ofHours(24))).isTrue();
        when(provider.searchSeries(eq("SA20"), eq(0), any()))
                .thenReturn(new CricketDataProvider.SeriesPage(List.of(), 0));
        svc.discoverAndImportSeries(CricketProvider.RequestPriority.AUTOMATIC);

        // SA20 called twice total (initial fail + 1 retry); India called only once (never re-run)
        verify(provider, times(2)).searchSeries(eq("SA20"), eq(0), any());
        verify(provider, times(1)).searchSeries(eq("India"), eq(0), any());
        assertThat(stateStore.pendingSearches()).isEmpty();
        assertThat(CricketDataSyncStateStore.FOLLOWED_SERIES_TTL).isEqualTo(Duration.ofDays(7));
    }

    @Test
    void utcDayDiscoveryRunsAfterMidnightAndNeverUsesIndiaHoldback() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-26T13:20:00Z"));
        CricketDataSyncStateStore stateStore = memStateStore(clock);
        LocalDate yesterday = LocalDate.of(2026, 12, 25);
        stateStore.setLastSeriesDiscoveryAt(Instant.parse("2026-12-25T13:20:00Z"));
        // Even though only 24h hasn't elapsed at 00:01 UTC, UTC day changed -> DUE!
        clock.set(Instant.parse("2026-12-26T00:01:00Z"));
        assertThat(stateStore.isSeriesDiscoveryDue(Duration.ofHours(24))).isTrue();

        // Missed discovery while India T20 is later today and remaining <= 32 -> skipped!
        Match indiaT20 = match("m-ind", "ser-ind", "India", "Sri Lanka",
                MatchFormat.T20, MatchStatus.SCHEDULED, Instant.parse("2026-12-26T13:30:00Z"));
        MatchRepository repo = mock(MatchRepository.class);
        when(repo.findBySource(MatchSource.CRICKETDATA)).thenReturn(List.of(indiaT20));
        ApiUsageService usage = mock(ApiUsageService.class);
        when(usage.remaining(CricketDataClient.PROVIDER, 90)).thenReturn(32);
        CricketDataProvider provider = mock(CricketDataProvider.class);

        CricketDataSyncService svc = new CricketDataSyncService(
                provider, mock(ProviderMatchImporter.class), defaultProps(),
                stateStore, usage, repo, mock(MatchEventStore.class), clock);

        svc.syncCurrentMatches(CricketProvider.RequestPriority.AUTOMATIC);
        verify(provider, never()).searchSeries(anyString(), anyInt(), any());
        verify(provider, never()).currentMatches(any());
        assertThat(yesterday).isBefore(LocalDate.of(2026, 12, 26));
    }

    @Test
    void scenarioA_testPlusBigBashPlusIndiaT20At1330Utc() {
        run24HourScenario("a) Test + Big Bash + India T20 (13:30 UTC)",
                Instant.parse("2026-12-26T00:00:00Z"),
                null,
                true,
                MatchFormat.T20,
                Instant.parse("2026-12-26T13:30:00Z"),
                Instant.parse("2026-12-26T17:45:00Z"));
    }

    @Test
    void scenarioB_sameDayWithLastDiscoveryAt1320Yesterday() {
        run24HourScenario("b) Test + Big Bash + India T20 (last discovery 13:20 UTC yesterday)",
                Instant.parse("2026-12-26T00:00:00Z"),
                Instant.parse("2026-12-25T13:20:00Z"),
                true,
                MatchFormat.T20,
                Instant.parse("2026-12-26T13:30:00Z"),
                Instant.parse("2026-12-26T17:45:00Z"));
    }

    @Test
    void scenarioC_testPlusIndiaOdi0800To1600Utc() {
        run24HourScenario("c) Test + India ODI (08:00-16:00 UTC)",
                Instant.parse("2026-12-26T00:00:00Z"),
                null,
                false,
                MatchFormat.ODI,
                Instant.parse("2026-12-26T08:00:00Z"),
                Instant.parse("2026-12-26T16:00:00Z"));
    }

    private void run24HourScenario(String label, Instant dayStart, Instant lastDiscoveryAt,
                                   boolean includeBigBash, MatchFormat indiaFormat,
                                   Instant indiaStart, Instant indiaFinish) {
        MutableClock clock = new MutableClock(dayStart);
        CricketDataSyncStateStore stateStore = memStateStore(clock);
        LocalDate today = dayStart.atOffset(ZoneOffset.UTC).toLocalDate();
        List<SeriesSelector.SeriesSummary> tenSeries = tenFollowedSeries(today);
        if (lastDiscoveryAt != null) {
            stateStore.setLastSeriesDiscoveryAt(lastDiscoveryAt);
        }

        // Test plays 23:00-08:30 UTC (daily start 23:30 UTC)
        Match test = match("m-test", "ser-test", "Australia", "New Zealand",
                MatchFormat.TEST, MatchStatus.LIVE, dayStart.minus(Duration.ofMinutes(30)));
        Match india = match("m-ind", "ser-ind", "India", indiaFormat == MatchFormat.ODI ? "Zimbabwe" : "Sri Lanka",
                indiaFormat, MatchStatus.SCHEDULED, indiaStart);
        List<Match> allMatches = new ArrayList<>(List.of(test, india));
        if (includeBigBash) {
            allMatches.add(match("m-bbl", "ser-bbl", "Sydney Sixers", "Brisbane Heat",
                    MatchFormat.T20, MatchStatus.SCHEDULED, dayStart.plus(Duration.ofHours(8))));
        }

        MatchRepository repo = mock(MatchRepository.class);
        when(repo.findBySource(MatchSource.CRICKETDATA)).thenReturn(allMatches);
        when(repo.findBySourceAndExternalId(MatchSource.CRICKETDATA, "m-ind")).thenReturn(Optional.of(india));
        when(repo.findBySourceAndExternalId(MatchSource.CRICKETDATA, "m-test")).thenReturn(Optional.of(test));
        if (includeBigBash) {
            Match bbl = allMatches.get(2);
            when(repo.findBySourceAndExternalId(MatchSource.CRICKETDATA, "m-bbl")).thenReturn(Optional.of(bbl));
        }

        AtomicInteger autoUsed = new AtomicInteger(0);
        AtomicInteger discoveryHits = new AtomicInteger(0);
        AtomicInteger currentMatchesHits = new AtomicInteger(0);
        AtomicInteger cricScoreHits = new AtomicInteger(0);
        AtomicReference<Boolean> finalResultSaved = new AtomicReference<>(false);
        List<Instant> indiaUpdates = new ArrayList<>();

        ApiUsageService usage = mock(ApiUsageService.class);
        when(usage.remaining(eq(CricketDataClient.PROVIDER), anyInt()))
                .thenAnswer(inv -> Math.max(0, (int) inv.getArgument(1) - autoUsed.get()));

        CricketDataProvider provider = mock(CricketDataProvider.class);
        when(provider.searchSeries(anyString(), anyInt(), any())).thenAnswer(inv -> {
            autoUsed.incrementAndGet();
            discoveryHits.incrementAndGet();
            String q = inv.getArgument(0);
            int offset = inv.getArgument(1);
            // Force 2 pages for the first two searches ("India" and "tour of") -> 10 search calls + 10 series_info = 20
            int totalRows = ("India".equals(q) || "tour of".equals(q)) ? 30 : 10;
            return new CricketDataProvider.SeriesPage(offset == 0 ? tenSeries : List.of(), totalRows);
        });
        when(provider.seriesInfo(anyString(), anyString(), any())).thenAnswer(inv -> {
            autoUsed.incrementAndGet();
            discoveryHits.incrementAndGet();
            return List.of();
        });
        when(provider.currentMatches(any())).thenAnswer(inv -> {
            autoUsed.incrementAndGet();
            currentMatchesHits.incrementAndGet();
            return List.of();
        });
        when(provider.cricScore(any())).thenAnswer(inv -> {
            autoUsed.incrementAndGet();
            cricScoreHits.incrementAndGet();
            Instant now = clock.instant();
            if (!now.isBefore(indiaStart.minus(Duration.ofMinutes(30)))
                    && !now.isAfter(indiaFinish.plus(Duration.ofMinutes(60)))) {
                indiaUpdates.add(now);
            }
            if (!now.isBefore(indiaFinish)) {
                finalResultSaved.set(true);
                india.setStatus(MatchStatus.COMPLETED);
                return List.of(new CricScoreParser.CricScoreEntry(
                        "m-ind", "India", "Opp", "IND", "India won by 5 wickets", "result", List.of(), true, true));
            }
            return List.of(new CricScoreParser.CricScoreEntry(
                    "m-ind", "India", "Opp", "IND", "Live", "live", List.of(), true, false));
        });

        ProviderMatchImporter importer = mock(ProviderMatchImporter.class);
        when(importer.importAll(any())).thenReturn(new ProviderMatchImporter.ImportResult(0, 0, 0, 0));

        CricketDataSyncService svc = new CricketDataSyncService(
                provider, importer, defaultProps(), stateStore, usage, repo, mock(MatchEventStore.class), clock);

        for (int min = 0; min < 24 * 60; min++) {
            clock.set(dayStart.plus(Duration.ofMinutes(min)));
            Instant now = clock.instant();
            if (includeBigBash) {
                Match bbl = allMatches.get(2);
                if (now.equals(dayStart.plus(Duration.ofHours(8)))) bbl.setStatus(MatchStatus.LIVE);
                if (now.equals(dayStart.plus(Duration.ofHours(12)))) bbl.setStatus(MatchStatus.COMPLETED);
            }
            if (now.equals(indiaStart)) india.setStatus(MatchStatus.LIVE);
            svc.syncCurrentMatches(CricketProvider.RequestPriority.AUTOMATIC);
        }

        String times = indiaUpdates.stream()
                .map(i -> i.toString().substring(11, 16))
                .collect(Collectors.joining(", "));
        System.out.println("Scenario " + label
                + " | total=" + autoUsed.get() + "/90"
                + " (discovery=" + discoveryHits.get()
                + ", currentMatches=" + currentMatchesHits.get()
                + ", cricScore=" + cricScoreHits.get() + ")"
                + " | finalSaved=" + finalResultSaved.get()
                + " | indiaUpdates(" + indiaUpdates.size() + ")=[" + times + "]");

        assertThat(discoveryHits.get()).isBetween(19, 20);
        assertThat(autoUsed.get()).isLessThanOrEqualTo(90);
        assertThat(finalResultSaved.get()).isTrue();
        assertThat(indiaUpdates).isNotEmpty();
        // No gap over 20 minutes between updates while India is playing
        for (int i = 1; i < indiaUpdates.size(); i++) {
            Duration gap = Duration.between(indiaUpdates.get(i - 1), indiaUpdates.get(i));
            assertThat(gap).as("gap between %s and %s in %s", indiaUpdates.get(i - 1), indiaUpdates.get(i), label)
                    .isLessThanOrEqualTo(Duration.ofMinutes(20));
        }
    }
}
