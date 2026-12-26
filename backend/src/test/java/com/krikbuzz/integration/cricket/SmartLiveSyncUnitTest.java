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
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pure unit tests (no Spring context, no network) covering followed-series gating,
 * Test play windows, stale LIVE detection, India 27-request holdback, failure isolation/backoff,
 * lastCheckedAt updates, dynamic delay threshold, and a simulated 24-hour fake-clock run.
 */
class SmartLiveSyncUnitTest {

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
        return SeriesSelector.summary(id, name, day.toString(), day.toString(), day);
    }

    private static CricketDataProperties defaultProps() {
        return new CricketDataProperties(
                "http://localhost", "key", Duration.ofSeconds(3), Duration.ofSeconds(8),
                0, Duration.ofMillis(10), 100, 10, Duration.ofMinutes(10), Duration.ofMinutes(3),
                true, Duration.ofMinutes(10), Duration.ofHours(24), Duration.ofHours(6),
                10, 10, 2, List.of("India"));
    }

    private static CricketDataSyncStateStore memStateStore(MutableClock clock) {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        return new CricketDataSyncStateStore(redis, new ObjectMapper().findAndRegisterModules(), clock);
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
        // Test starts daily at 08:00 UTC -> play window [07:30, 17:00] UTC
        Match test = match("m-test", "ser-followed", "South Africa", "England",
                MatchFormat.TEST, MatchStatus.LIVE, Instant.parse("2026-12-25T08:00:00Z"));

        MatchRepository repo = mock(MatchRepository.class);
        when(repo.findBySource(MatchSource.CRICKETDATA)).thenReturn(List.of(unfollowed, test));

        CricketDataSyncService svc = new CricketDataSyncService(
                mock(CricketDataProvider.class), mock(ProviderMatchImporter.class), defaultProps(),
                stateStore, mock(ApiUsageService.class), repo, mock(MatchEventStore.class), clock);

        // 02:00 UTC: unfollowed ignored, Test overnight -> false
        assertThat(svc.hasLiveOrImminentMatch()).isFalse();
        // 07:29 UTC: just before 30m window -> false
        clock.set(Instant.parse("2026-12-26T07:29:00Z"));
        assertThat(svc.hasLiveOrImminentMatch()).isFalse();
        // 07:30 UTC: 30m before daily start -> true
        clock.set(Instant.parse("2026-12-26T07:30:00Z"));
        assertThat(svc.hasLiveOrImminentMatch()).isTrue();
        // 17:00 UTC: 9h after daily start -> true
        clock.set(Instant.parse("2026-12-26T17:00:00Z"));
        assertThat(svc.hasLiveOrImminentMatch()).isTrue();
        // 17:01 UTC: past stumps -> false
        clock.set(Instant.parse("2026-12-26T17:01:00Z"));
        assertThat(svc.hasLiveOrImminentMatch()).isFalse();
    }

    @Test
    void testPlayWindowWrapsAcrossUtcMidnight() {
        // Australia/NZ Test starting daily at 23:30 UTC -> plays [23:00, 08:30] UTC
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
    void holdsBack27RequestsForIndiaMatchLaterSameUtcDay() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-26T09:00:00Z"));
        CricketDataSyncStateStore stateStore = memStateStore(clock);
        stateStore.markSeriesDiscoveryDone(
                List.of(series("ser-bbl", "BBL", LocalDate.of(2026, 12, 26)),
                        series("ser-ind", "IND", LocalDate.of(2026, 12, 26))),
                Duration.ofHours(24));

        Match bbl = match("m-bbl", "ser-bbl", "Sydney Sixers", "Brisbane Heat",
                MatchFormat.T20, MatchStatus.LIVE, Instant.parse("2026-12-26T08:00:00Z"));
        Match india = match("m-ind", "ser-ind", "India", "Sri Lanka",
                MatchFormat.T20, MatchStatus.SCHEDULED, Instant.parse("2026-12-26T13:30:00Z"));
        // West Indies must NOT trigger India holdback
        Match wi = match("m-wi", "ser-bbl", "West Indies", "England",
                MatchFormat.T20, MatchStatus.SCHEDULED, Instant.parse("2026-12-26T15:00:00Z"));

        assertThat(CricketDataSyncService.isIndiaMatch(wi)).isFalse();
        assertThat(CricketDataSyncService.isIndiaMatch(india)).isTrue();

        MatchRepository repo = mock(MatchRepository.class);
        when(repo.findBySource(MatchSource.CRICKETDATA)).thenReturn(List.of(bbl, india, wi));

        ApiUsageService usage = mock(ApiUsageService.class);
        when(usage.remaining(CricketDataClient.PROVIDER, 90)).thenReturn(27);

        CricketDataSyncService svc = new CricketDataSyncService(
                mock(CricketDataProvider.class), mock(ProviderMatchImporter.class), defaultProps(),
                stateStore, usage, repo, mock(MatchEventStore.class), clock);

        // At 09:00 UTC with 27 remaining and India at 13:30 UTC -> stop polling BBL to preserve 27 for India
        assertThat(svc.hasIndiaMatchLaterToday()).isTrue();
        assertThat(svc.effectiveScoreInterval()).isNull();
        assertThat(svc.scoreDelayThresholdMs()).isEqualTo(Duration.ofMinutes(80).toMillis());

        // At 13:00 UTC (India imminent!) -> India match runs at full 10m base interval
        clock.set(Instant.parse("2026-12-26T13:00:00Z"));
        assertThat(svc.hasActiveIndiaMatch()).isTrue();
        assertThat(svc.effectiveScoreInterval()).isEqualTo(Duration.ofMinutes(10));
        assertThat(svc.scoreDelayThresholdMs()).isEqualTo(Duration.ofMinutes(20).toMillis());
    }

    @Test
    void failingSeriesAndCurrentMatchesDoNotBlockCricScoreAndBackOffProperly() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-26T23:40:00Z"));
        CricketDataSyncStateStore stateStore = memStateStore(clock);
        var prev = List.of(series("ser-1", "England tour of South Africa", LocalDate.of(2026, 12, 26)));
        stateStore.markSeriesDiscoveryDone(prev, Duration.ofHours(24));
        // Expire lastSeries so discovery attempts again
        clock.advance(Duration.ofHours(25));
        Instant checkTime = clock.instant(); // 2026-12-28T00:40:00Z

        Match live = match("m-1", "ser-1", "South Africa", "England",
                MatchFormat.T20, MatchStatus.LIVE, checkTime.minus(Duration.ofHours(1)));
        MatchRepository repo = mock(MatchRepository.class);
        when(repo.findBySource(MatchSource.CRICKETDATA)).thenReturn(List.of(live));
        when(repo.findBySourceAndExternalId(MatchSource.CRICKETDATA, "m-1")).thenReturn(Optional.of(live));

        CricketDataProvider provider = mock(CricketDataProvider.class);
        when(provider.searchSeries(anyString(), anyInt(), any()))
                .thenThrow(new CricketDataException(CricketDataException.Kind.QUOTA_EXHAUSTED, "quota"));
        when(provider.currentMatches(any())).thenThrow(new RuntimeException("boom"));
        when(provider.cricScore(any())).thenReturn(List.of(
                new CricScoreParser.CricScoreEntry("m-1", "South Africa", "England", "S", "Live", "live", List.of(), true, false)));

        ApiUsageService usage = mock(ApiUsageService.class);
        when(usage.remaining(anyString(), anyInt())).thenReturn(90);

        MatchEventStore eventStore = mock(MatchEventStore.class);
        ProviderMatchImporter importer = mock(ProviderMatchImporter.class);
        when(importer.importAll(any())).thenReturn(new ProviderMatchImporter.ImportResult(1, 0, 0, 0));

        CricketDataSyncService svc = new CricketDataSyncService(
                provider, importer, defaultProps(), stateStore, usage, repo, eventStore, clock);

        svc.syncCurrentMatches(CricketProvider.RequestPriority.AUTOMATIC);

        // /cricScore still ran and updated lastCheckedAt despite both failures
        verify(provider).cricScore(CricketProvider.RequestPriority.AUTOMATIC);
        verify(eventStore).touchLastChecked(eq(live), eq(checkTime));
        // Previous followed series was kept intact
        assertThat(stateStore.followedSeries()).extracting(SeriesSelector.SeriesSummary::id).containsExactly("ser-1");
        // Both failed endpoints are backed off
        assertThat(stateStore.isSeriesDiscoveryDue(Duration.ofHours(24))).isFalse();
        assertThat(stateStore.isCurrentMatchesDue(Duration.ofHours(6))).isFalse();

        // After 29m, /currentMatches still backed off; after 30m it retries
        clock.advance(Duration.ofMinutes(29));
        assertThat(stateStore.isCurrentMatchesDue(Duration.ofHours(6))).isFalse();
        clock.advance(Duration.ofMinutes(1));
        assertThat(stateStore.isCurrentMatchesDue(Duration.ofHours(6))).isTrue();
        // Series retry backoff is 1h (not 24h)
        assertThat(stateStore.isSeriesDiscoveryDue(Duration.ofHours(24))).isFalse();
        clock.advance(Duration.ofMinutes(30));
        assertThat(stateStore.isSeriesDiscoveryDue(Duration.ofHours(24))).isTrue();

        // Near UTC midnight (23:40 UTC), backoff caps at 20m (next UTC midnight)
        clock.set(Instant.parse("2026-12-26T23:40:00Z"));
        assertThat(svc.nextSeriesRetryBackoff()).isEqualTo(Duration.ofMinutes(20));
    }

    @Test
    void simulates24HoursWithTestAtStumpsAndIndiaT20At1330Utc() {
        Instant dayStart = Instant.parse("2026-12-26T00:00:00Z");
        MutableClock clock = new MutableClock(dayStart);
        CricketDataSyncStateStore stateStore = memStateStore(clock);

        LocalDate today = LocalDate.of(2026, 12, 26);
        // Test at stumps: daily start 23:30 UTC (plays 23:00-08:30 UTC), so it's at stumps during the day
        Match test = match("m-test", "ser-test", "Australia", "New Zealand",
                MatchFormat.TEST, MatchStatus.LIVE, Instant.parse("2026-12-25T23:30:00Z"));
        // India T20 at 13:30 UTC (imminent from 13:00, finishes ~17:30 UTC -> 28 ticks at 10m intervals)
        Match india = match("m-ind", "ser-ind", "India", "Sri Lanka",
                MatchFormat.T20, MatchStatus.SCHEDULED, Instant.parse("2026-12-26T13:30:00Z"));

        MatchRepository repo = mock(MatchRepository.class);
        when(repo.findBySource(MatchSource.CRICKETDATA)).thenReturn(List.of(test, india));
        when(repo.findBySourceAndExternalId(MatchSource.CRICKETDATA, "m-ind")).thenReturn(Optional.of(india));
        when(repo.findBySourceAndExternalId(MatchSource.CRICKETDATA, "m-test")).thenReturn(Optional.of(test));

        AtomicInteger autoUsed = new AtomicInteger(0);
        ApiUsageService usage = mock(ApiUsageService.class);
        when(usage.remaining(eq(CricketDataClient.PROVIDER), anyInt()))
                .thenAnswer(inv -> Math.max(0, (int) inv.getArgument(1) - autoUsed.get()));

        CricketDataProvider provider = mock(CricketDataProvider.class);
        when(provider.searchSeries(anyString(), anyInt(), any())).thenAnswer(inv -> {
            autoUsed.incrementAndGet();
            return new CricketDataProvider.SeriesPage(List.of(
                    series("ser-test", "New Zealand tour of Australia", today),
                    series("ser-ind", "Sri Lanka tour of India", today)), 2);
        });
        when(provider.seriesInfo(anyString(), anyString(), any())).thenAnswer(inv -> {
            autoUsed.incrementAndGet();
            return List.of();
        });
        when(provider.currentMatches(any())).thenAnswer(inv -> {
            autoUsed.incrementAndGet();
            return List.of();
        });
        List<Instant> indiaUpdates = new java.util.ArrayList<>();
        when(provider.cricScore(any())).thenAnswer(inv -> {
            autoUsed.incrementAndGet();
            Instant now = clock.instant();
            if (!now.isBefore(Instant.parse("2026-12-26T13:00:00Z"))
                    && !now.isAfter(Instant.parse("2026-12-26T17:30:00Z"))) {
                indiaUpdates.add(now);
            }
            return List.of(new CricScoreParser.CricScoreEntry("m-ind", "India", "Sri Lanka", "IND", "Live", "live", List.of(), true, false));
        });

        ProviderMatchImporter importer = mock(ProviderMatchImporter.class);
        when(importer.importAll(any())).thenReturn(new ProviderMatchImporter.ImportResult(0, 0, 0, 0));

        CricketDataSyncService svc = new CricketDataSyncService(
                provider, importer, defaultProps(), stateStore, usage, repo, mock(MatchEventStore.class), clock);

        // Simulate 24h in 1-minute scheduler ticks
        for (int min = 0; min < 24 * 60; min++) {
            clock.set(dayStart.plus(Duration.ofMinutes(min)));
            // Transition India T20 status like the real match lifecycle
            if (min == 13 * 60 + 30) india.setStatus(MatchStatus.LIVE);
            if (min == 17 * 60 + 31) india.setStatus(MatchStatus.COMPLETED);
            svc.syncCurrentMatches(CricketProvider.RequestPriority.AUTOMATIC);
        }

        System.out.println("Simulated 24h automatic requests: " + autoUsed.get()
                + "/90, India T20 updates: " + indiaUpdates.size());

        // Total automatic requests must stay <= 90 (keeping 10-request reserve)
        assertThat(autoUsed.get()).isLessThanOrEqualTo(90);
        // India T20 window [13:00, 17:30] = 270m -> 28 updates spaced exactly 10m apart
        assertThat(indiaUpdates).hasSizeGreaterThanOrEqualTo(27);
        for (int i = 1; i < indiaUpdates.size(); i++) {
            assertThat(Duration.between(indiaUpdates.get(i - 1), indiaUpdates.get(i)))
                    .isEqualTo(Duration.ofMinutes(10));
        }
        // Test at stumps (e.g. 10:00-12:59 and 17:31-22:59) was NOT polled
        verify(provider, never()).match(anyString(), any());
    }
}
