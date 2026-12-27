package com.krikbuzz.integration.cricket;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.support.TestUsers;
import com.krikbuzz.user.Role;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises the real client, retry, quota, cache, normalizer and importer against a local stub server.
 * No request ever leaves the machine and no real API key is used.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CricketDataIntegrationTest {

    static final StubHttpServer STUB;
    static final String TEST_KEY = "test-key-not-real";

    static {
        try {
            STUB = new StubHttpServer();
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("krikbuzz.cricketdata.base-url", STUB::baseUrl);
        r.add("krikbuzz.cricketdata.api-key", () -> TEST_KEY);
        r.add("krikbuzz.cricketdata.read-timeout", () -> "300ms");
        r.add("krikbuzz.cricketdata.retry-backoff", () -> "10ms");
        r.add("krikbuzz.cricketdata.max-retries", () -> "2");
    }

    @AfterAll
    static void stop() {
        STUB.close();
    }

    @Autowired CricketDataClient client;
    @Autowired CricketDataProvider provider;
    @Autowired CricketDataSyncService sync;
    @Autowired CricketDataSyncStateStore stateStore;
    @Autowired ScorecardAutoLoader autoLoader;
    @Autowired ScorecardService scorecards;
    @Autowired ProviderMatchImporter importer;
    @Autowired ApiUsageService usage;
    @Autowired MatchRepository matches;
    @Autowired com.krikbuzz.match.MatchEventStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired com.krikbuzz.ai.MatchContextBuilder aiContext;
    @Autowired TestUsers testUsers;
    @Autowired org.springframework.data.redis.core.StringRedisTemplate redis;

    @BeforeEach
    void reset() {
        STUB.reset();
        provider.clearCache();
        stateStore.reset();
        redis.delete("cricketdata:scorecard:" + RECORDED_ID);
        jdbc.update("DELETE FROM api_usage");
        jdbc.update("DELETE FROM matches WHERE source = 'CRICKETDATA'");
        jdbc.update("DELETE FROM teams WHERE external_source = 'CRICKETDATA'");
    }

    @Test
    void fetchesNormalizesAndRecordsUsage() throws Exception {
        STUB.enqueue(200, fixture());
        var list = provider.currentMatches(CricketProvider.RequestPriority.AUTOMATIC);

        assertThat(list).hasSize(2);
        ProviderMatch live = list.get(0);
        assertThat(live.provider()).isEqualTo("CRICKETDATA");
        assertThat(live.teams()).containsExactly("Test Alpha", "Test Beta");
        assertThat(live.scores().get(1).runs()).isEqualTo(141);
        assertThat(list.get(1).scores().get(1).legalBalls()).isEqualTo(47 * 6 + 3);
        assertThat(STUB.requests()).singleElement().satisfies(uri -> {
            assertThat(uri).startsWith("/v1/currentMatches?");
            assertThat(uri).contains("apikey=" + TEST_KEY).contains("offset=0");
        });
        var today = usage.today("CRICKETDATA");
        assertThat(today.requestsMade()).isEqualTo(1);
        assertThat(today.providerHitsToday()).isEqualTo(7);
        assertThat(today.providerHitsLimit()).isEqualTo(100);
    }

    @Test
    void cacheServesRepeatCallsWithoutNewRequests() throws Exception {
        STUB.enqueue(200, fixture());
        provider.currentMatches(CricketProvider.RequestPriority.AUTOMATIC);
        provider.currentMatches(CricketProvider.RequestPriority.AUTOMATIC);
        assertThat(STUB.requests()).hasSize(1);
        // match_info is its own call (it carries toss and winner, which currentMatches lacks), then cached
        STUB.enqueue(200, recorded());
        provider.match(RECORDED_ID, CricketProvider.RequestPriority.AUTOMATIC);
        provider.match(RECORDED_ID, CricketProvider.RequestPriority.AUTOMATIC);
        assertThat(STUB.requests()).hasSize(2);
        assertThat(STUB.requests().get(1)).startsWith("/v1/match_info?").contains("id=" + RECORDED_ID);
    }

    @Test
    void singleMatchSyncUsesRecordedMatchInfoWithProviderQuirks() throws Exception {
        STUB.enqueue(200, recorded());
        mvc.perform(post("/api/v1/admin/integrations/cricketdata/matches/" + RECORDED_ID + "/sync")
                        .header("Authorization", testUsers.bearer(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(1));
        Match m = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, RECORDED_ID).orElseThrow();
        assertThat(m.getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(m.getFormat()).isEqualTo(com.krikbuzz.match.MatchFormat.ODI);
        assertThat(m.getTossDecision()).isEqualTo(com.krikbuzz.match.TossDecision.BAT);
        assertThat(jdbc.queryForObject("SELECT t.name FROM matches m JOIN teams t ON t.id = m.toss_winner_team_id WHERE m.id = ?",
                String.class, m.getId())).isEqualTo("Kerala"); // provider sent "kerala"
        assertThat(jdbc.queryForObject("SELECT t.name FROM matches m JOIN teams t ON t.id = m.winner_team_id WHERE m.id = ?",
                String.class, m.getId())).isEqualTo("Karnataka");
        // innings labels are kept exactly as the provider sent them, never rewritten
        var lines = store.currentState(m.getId()).snapshot.lines();
        assertThat(lines).extracting(l -> l.inning()).containsExactly("kerala Inning 1", "Karnataka,Kerala Inning 1");
        assertThat(lines.get(1).runs()).isEqualTo(225);
        // the AI context for a real match states the toss and labels the data source
        String ctx = aiContext.build(m.getId()).text();
        assertThat(ctx).contains("TOSS: Kerala won and chose to bat", "DATA SOURCE: Real match data from CricketData");
    }

    @Test
    void invalidKeyFailsFastWithoutRetry() {
        STUB.enqueue(200, "{\"status\":\"failure\",\"reason\":\"Invalid API Key\"}");
        assertThatThrownBy(() -> client.get("currentMatches", Map.of(), 100))
                .isInstanceOfSatisfying(CricketDataException.class,
                        e -> assertThat(e.kind()).isEqualTo(CricketDataException.Kind.AUTH_FAILED))
                .hasMessageNotContaining(TEST_KEY);
        assertThat(STUB.requests()).hasSize(1);
    }

    @Test
    void invalidSubscriptionAsReturnedLiveIsAuthFailure() {
        // Shape observed from the live API on 2026-12-21 with a dummy key (HTTP 200, key echoed back).
        STUB.enqueue(200, "{\"apikey\":\"" + TEST_KEY + "\",\"status\":\"failure\",\"reason\":\"Subscription invalid\"}");
        assertThatThrownBy(() -> client.get("currentMatches", Map.of(), 100))
                .isInstanceOfSatisfying(CricketDataException.class,
                        e -> assertThat(e.kind()).isEqualTo(CricketDataException.Kind.AUTH_FAILED))
                .hasMessageNotContaining(TEST_KEY);
        assertThat(STUB.requests()).hasSize(1);
    }

    @Test
    void retriesTransientServerErrors() throws Exception {
        STUB.enqueue(503, "{}");
        STUB.enqueue(500, "{}");
        STUB.enqueue(200, fixture());
        assertThat(client.get("currentMatches", Map.of(), 100).data().size()).isEqualTo(2);
        assertThat(STUB.requests()).hasSize(3);
        assertThat(usage.today("CRICKETDATA").requestsMade()).isEqualTo(3); // every attempt counts against quota
    }

    @Test
    void timeoutsAreRetriedThenReported() {
        for (int i = 0; i < 3; i++) STUB.enqueueDelayed(200, "{\"status\":\"success\",\"data\":[]}", 1000);
        assertThatThrownBy(() -> client.get("currentMatches", Map.of(), 100))
                .isInstanceOfSatisfying(CricketDataException.class,
                        e -> assertThat(e.kind()).isEqualTo(CricketDataException.Kind.TRANSIENT))
                .hasMessageNotContaining(TEST_KEY);
        assertThat(STUB.requests()).hasSize(3);
    }

    @Test
    void http429IsNotRetried() {
        STUB.enqueue(429, "{}");
        assertThatThrownBy(() -> client.get("currentMatches", Map.of(), 100))
                .isInstanceOfSatisfying(CricketDataException.class,
                        e -> assertThat(e.kind()).isEqualTo(CricketDataException.Kind.RATE_LIMITED));
        assertThat(STUB.requests()).hasSize(1);
    }

    @Test
    void exhaustedBudgetMakesNoRequest() throws Exception {
        STUB.enqueue(200, fixture());
        client.get("currentMatches", Map.of(), 1);
        assertThatThrownBy(() -> client.get("currentMatches", Map.of(), 1))
                .isInstanceOfSatisfying(CricketDataException.class,
                        e -> assertThat(e.kind()).isEqualTo(CricketDataException.Kind.QUOTA_EXHAUSTED));
        assertThat(STUB.requests()).hasSize(1);
    }

    @Test
    void importIsIdempotentAndMapsExternalIds() throws Exception {
        stateStore.markSeriesDiscoveryDone(java.util.List.of(), java.time.Duration.ofHours(24));
        STUB.enqueue(200, fixture());
        STUB.enqueue(200, "{\"status\":\"success\",\"data\":[]}");
        var first = sync.syncCurrentMatches(CricketProvider.RequestPriority.MANUAL);
        assertThat(first.created()).isEqualTo(2);

        provider.clearCache();
        stateStore.reset();
        stateStore.markSeriesDiscoveryDone(java.util.List.of(), java.time.Duration.ofHours(24));
        STUB.enqueue(200, fixture());
        STUB.enqueue(200, "{\"status\":\"success\",\"data\":[]}");
        var second = sync.syncCurrentMatches(CricketProvider.RequestPriority.MANUAL);
        assertThat(second.created()).isZero();
        assertThat(second.updated()).isZero();

        Match live = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, "11111111-aaaa-4bbb-8ccc-000000000001")
                .orElseThrow();
        assertThat(live.getStatus()).isEqualTo(MatchStatus.LIVE);
        Match done = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, "11111111-aaaa-4bbb-8ccc-000000000002")
                .orElseThrow();
        assertThat(done.getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(done.getResultText()).isEqualTo("Fixture Gamma won by 5 wickets");
        assertThat(jdbc.queryForObject("SELECT t.name FROM matches m JOIN teams t ON t.id = m.winner_team_id WHERE m.id = ?",
                String.class, done.getId())).isEqualTo("Fixture Gamma");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM teams WHERE external_source = 'CRICKETDATA'", Integer.class)).isEqualTo(4);

        // one SCORE_SNAPSHOT per match despite two polls with identical content
        assertThat(snapshotCount(live.getId())).isEqualTo(1);
        assertThat(snapshotCount(done.getId())).isEqualTo(1);

        // a changed score produces exactly one new snapshot and updates the state
        provider.clearCache();
        stateStore.reset();
        stateStore.markSeriesDiscoveryDone(java.util.List.of(), java.time.Duration.ofHours(24));
        STUB.enqueue(200, fixture().replace("\"r\": 141, \"w\": 3, \"o\": 15", "\"r\": 150, \"w\": 3, \"o\": 16"));
        STUB.enqueue(200, "{\"status\":\"success\",\"data\":[]}");
        sync.syncCurrentMatches(CricketProvider.RequestPriority.MANUAL);
        assertThat(snapshotCount(live.getId())).isEqualTo(2);
        assertThat(snapshotCount(done.getId())).isEqualTo(1);
        var state = store.currentState(live.getId());
        assertThat(state.snapshot.lines().get(1).runs()).isEqualTo(150);
        assertThat(state.snapshot.provider()).isEqualTo("CRICKETDATA");
        assertThat(state.innings).isEmpty(); // real data never mixed into ball-by-ball innings

        // an incoming empty score with a status text keeps the existing stored score lines
        STUB.enqueue(200, "{\"status\":\"success\",\"data\":[{\"id\":\"11111111-aaaa-4bbb-8ccc-000000000001\",\"t1\":\"Test Alpha [TA]\",\"t2\":\"Test Beta [TB]\",\"t1s\":\"\",\"t2s\":\"\",\"ms\":\"live\",\"status\":\"Rain delay\"}]}");
        sync.refreshScoresFromCricScore(CricketProvider.RequestPriority.MANUAL);
        var preserved = store.currentState(live.getId());
        assertThat(preserved.snapshot.lines()).hasSize(2);
        assertThat(preserved.snapshot.lines().get(1).runs()).isEqualTo(150);
        assertThat(preserved.snapshot.statusText()).isEqualTo("Rain delay");
    }

    @Test
    void failingSeriesDoesNotStopOthersAndDiscoveryIsCachedAcrossRuns() {
        String today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
        String seriesJson = "{\"status\":\"success\",\"info\":{\"totalRows\":2},\"data\":[" +
                "{\"id\":\"ser-bad\",\"name\":\"India tour of Bad, 2026\",\"startDate\":\"" + today + "\",\"endDate\":\"" + today + "\"}," +
                "{\"id\":\"ser-ok\",\"name\":\"England tour of South Africa, 2026\",\"startDate\":\"" + today + "\",\"endDate\":\"" + today + "\"}" +
                "]}";
        String okInfo = "{\"status\":\"success\",\"data\":{\"info\":{},\"matchList\":[{" +
                "\"id\":\"ser-match-1\",\"name\":\"South Africa vs England, 2nd Test, England tour of South Africa, 2026\"," +
                "\"matchType\":\"test\",\"status\":\"Day 1\",\"venue\":\"Cape Town\",\"dateTimeGMT\":\"" + today + "T08:00:00\"," +
                "\"teams\":[\"South Africa\",\"England\"],\"matchStarted\":true,\"matchEnded\":false}]}}";
        // Enqueue responses for each configured search (8 searches -> first returns 2 series, others empty)
        STUB.enqueue(200, seriesJson);
        for (int i = 0; i < 7; i++) STUB.enqueue(200, "{\"status\":\"success\",\"info\":{\"totalRows\":0},\"data\":[]}");
        // First series fails (500 x 3 retries), second series succeeds
        STUB.enqueue(500, "{}");
        STUB.enqueue(500, "{}");
        STUB.enqueue(500, "{}");
        STUB.enqueue(200, okInfo);

        var r = sync.discoverAndImportSeries(CricketProvider.RequestPriority.MANUAL);
        assertThat(r.created()).isEqualTo(1);
        assertThat(matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, "ser-match-1")).isPresent();
        int requestsAfterFirst = STUB.requests().size();
        // Second syncCurrentMatches sees discovery is already done -> does NOT repeat /series or /series_info
        // And because match ser-match-1 is LIVE, it fetches /currentMatches and /cricScore (2 requests)
        STUB.enqueue(200, "{\"status\":\"success\",\"data\":[]}"); // currentMatches
        STUB.enqueue(200, "{\"status\":\"success\",\"data\":[]}"); // cricScore
        sync.syncCurrentMatches(CricketProvider.RequestPriority.MANUAL);
        assertThat(STUB.requests()).hasSize(requestsAfterFirst + 2);
    }

    @Test
    void automaticSyncSkipsCricScoreWhenNothingIsLiveOrImminent() {
        stateStore.markSeriesDiscoveryDone(java.util.List.of(), java.time.Duration.ofHours(24));
        stateStore.markCurrentMatchesDone(java.time.Duration.ofHours(6));
        assertThat(sync.hasLiveOrImminentMatch()).isFalse();

        sync.syncCurrentMatches(CricketProvider.RequestPriority.AUTOMATIC);
        assertThat(STUB.requests()).isEmpty();
    }

    @Test
    void throttlesIntervalWhenBudgetRunsLowAndReservesTenHits() {
        // Default: dailyLimit=100, dailyReserve=10 -> automaticBudget=90, pollInterval=10m
        assertThat(sync.effectiveScoreInterval()).isEqualTo(java.time.Duration.ofMinutes(10));

        // Use 50 hits -> 40 remaining (44% of 90) -> 2x = 20m
        assertThat(usage.tryReserveCost(CricketDataClient.PROVIDER, 50, 90)).isTrue();
        assertThat(sync.effectiveScoreInterval()).isEqualTo(java.time.Duration.ofMinutes(20));

        // Use 25 more (75 total) -> 15 remaining (16% of 90) -> 4x = 40m
        assertThat(usage.tryReserveCost(CricketDataClient.PROVIDER, 25, 90)).isTrue();
        assertThat(sync.effectiveScoreInterval()).isEqualTo(java.time.Duration.ofMinutes(40));

        // Use 15 more (90 total) -> 0 remaining -> null (keeps 10-call reserve intact)
        assertThat(usage.tryReserveCost(CricketDataClient.PROVIDER, 15, 90)).isTrue();
        assertThat(sync.effectiveScoreInterval()).isNull();
    }

    @Test
    void publicScorecardNeverCallsProviderAndAdminSyncChargesRealCost() throws Exception {
        STUB.enqueue(200, recorded());
        String admin = testUsers.bearer(Role.ADMIN);
        mvc.perform(post("/api/v1/admin/integrations/cricketdata/matches/" + RECORDED_ID + "/sync")
                        .header("Authorization", admin))
                .andExpect(status().isOk());
        Match m = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, RECORDED_ID).orElseThrow();
        int requestsBefore = STUB.requests().size();

        // Visitor GET /scorecard must NEVER call CricketData
        mvc.perform(get("/api/v1/matches/" + m.getId() + "/scorecard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        assertThat(STUB.requests()).hasSize(requestsBefore);

        // Admin scorecard sync reserves real hit cost (10)
        int usedBefore = usage.today(CricketDataClient.PROVIDER).requestsMade();
        STUB.enqueue(200, "{\"status\":\"success\",\"data\":{\"id\":\"" + RECORDED_ID + "\",\"status\":\"Done\",\"scorecard\":[{\"inning\":\"Kerala Inning 1\",\"batting\":[{\"batsman\":{\"name\":\"A\"},\"r\":10,\"b\":8,\"4s\":1,\"6s\":0,\"sr\":125,\"dismissal-text\":\"not out\"}],\"bowling\":[]}]}}");
        mvc.perform(post("/api/v1/admin/integrations/cricketdata/matches/" + RECORDED_ID + "/scorecard/sync")
                        .header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
        assertThat(usage.today(CricketDataClient.PROVIDER).requestsMade()).isEqualTo(usedBefore + 10);

        // Visitor GET now serves the cached scorecard with zero provider calls
        int requestsAfter = STUB.requests().size();
        mvc.perform(get("/api/v1/matches/" + m.getId() + "/scorecard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
        assertThat(STUB.requests()).hasSize(requestsAfter);
    }

    private static String card(String extra, int hitsUsed) {
        return "{\"status\":\"success\",\"data\":{\"id\":\"x\",\"status\":\"Done\"" + extra + ",\"scorecard\":[{\"inning\":\"Kerala Inning 1\","
                + "\"batting\":[{\"batsman\":{\"name\":\"A\"},\"r\":10,\"b\":8,\"4s\":1,\"6s\":0,\"sr\":125,\"dismissal-text\":\"not out\"}],"
                + "\"bowling\":[]}]},\"info\":{\"hitsUsed\":" + hitsUsed + "}}";
    }

    /** Imports the two fixture matches (neither is India) and gives them the wanted state. */
    private void twoMatches(String firstStatus, String secondStatus) throws Exception {
        STUB.enqueue(200, fixture());
        importer.importAll(provider.currentMatches(CricketProvider.RequestPriority.MANUAL));
        var ids = jdbc.queryForList("SELECT id FROM matches WHERE source = 'CRICKETDATA' ORDER BY id", Long.class);
        jdbc.update("UPDATE matches SET status = ?, scheduled_start = now() - interval '3 hours' WHERE id = ?", firstStatus, ids.get(0));
        jdbc.update("UPDATE matches SET status = ?, scheduled_start = now() - interval '1 day' WHERE id = ?", secondStatus, ids.get(1));
    }

    private int savedCards(boolean finalCard) {
        return jdbc.queryForObject("SELECT count(*) FROM provider_scorecards WHERE final_card = ?", Integer.class, finalCard);
    }

    @Test
    void finishedMatchesOfAnyTeamGetTheirScorecardOnceWithoutAnAdmin() throws Exception {
        twoMatches("COMPLETED", "COMPLETED");
        int before = usage.today(CricketDataClient.PROVIDER).requestsMade();
        STUB.enqueue(200, card("", 1));
        STUB.enqueue(200, card("", 1));

        assertThat(autoLoader.loadNext()).isTrue();
        // 10 is assumed for the first card, then the number CricketData reported is used
        assertThat(usage.today(CricketDataClient.PROVIDER).requestsMade()).isEqualTo(before + 10);
        assertThat(autoLoader.loadNext()).isTrue();
        assertThat(usage.today(CricketDataClient.PROVIDER).requestsMade()).isEqualTo(before + 11);
        assertThat(savedCards(true)).isEqualTo(2);
        assertThat(autoLoader.loadNext()).isFalse();

        // the card survives a lost Redis cache and is public
        long id = jdbc.queryForObject("SELECT min(match_id) FROM provider_scorecards", Long.class);
        mvc.perform(get("/api/v1/matches/" + id + "/scorecard"))
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.finalCard").value(true))
                .andExpect(jsonPath("$.innings[0].batting[0].name").value("A"));
    }

    @Test
    void automaticScorecardsKeepHitsForLiveScoresAndStayInsideTheirShare() throws Exception {
        twoMatches("COMPLETED", "COMPLETED");
        int requests = STUB.requests().size();
        jdbc.update("UPDATE api_usage SET request_count = 61"); // 29 of 90 left, 10 for a card would leave 19
        assertThat(autoLoader.loadNext()).isFalse();

        jdbc.update("UPDATE api_usage SET request_count = 1");
        assertThat(stateStore.tryReserveAutoScorecardHits(21, 30)).isTrue(); // 9 of the 30 left
        assertThat(autoLoader.loadNext()).isFalse();
        assertThat(STUB.requests()).hasSize(requests);
    }

    @Test
    void liveScorecardsRefreshOnlyWhenCheapAndAreReplacedAfterTheMatch() throws Exception {
        twoMatches("LIVE", "SCHEDULED");
        long id = jdbc.queryForObject("SELECT id FROM matches WHERE source = 'CRICKETDATA' AND status = 'LIVE'", Long.class);
        jdbc.update("UPDATE matches SET tournament_id = NULL");
        long series = jdbc.queryForObject("""
                INSERT INTO tournaments (name, format, external_source, external_id) VALUES ('Card series', 'T20', 'CRICKETDATA', 'card-series')
                ON CONFLICT (external_source, external_id) DO UPDATE SET name = EXCLUDED.name RETURNING id""", Long.class);
        jdbc.update("UPDATE matches SET tournament_id = ? WHERE id = ?", series, id);
        stateStore.markSeriesDiscoveryDone(java.util.List.of(new SeriesSelector.SeriesSummary(
                "card-series", "Card series", null, null, null, null)), java.time.Duration.ofHours(24));

        assertThat(autoLoader.loadNext()).isFalse(); // 10 hits: too expensive during play
        stateStore.saveReportedScorecardCost(1);
        STUB.enqueue(200, card(",\"matchEnded\":false", 1));
        assertThat(autoLoader.loadNext()).isTrue();
        assertThat(savedCards(false)).isEqualTo(1);
        assertThat(autoLoader.loadNext()).isFalse(); // fetched just now

        jdbc.update("UPDATE matches SET status = 'COMPLETED' WHERE id = ?", id);
        STUB.enqueue(200, card(",\"matchEnded\":true", 1));
        assertThat(autoLoader.loadNext()).isTrue();
        assertThat(savedCards(true)).isEqualTo(1);

        // an empty answer later never removes the saved card
        String ext = jdbc.queryForObject("SELECT external_id FROM matches WHERE id = ?", String.class, id);
        STUB.enqueue(200, "{\"status\":\"success\",\"data\":{\"id\":\"x\",\"scorecard\":[]}}");
        assertThat(scorecards.fetch(matches.findById(id).orElseThrow(), CricketProvider.RequestPriority.MANUAL).available()).isTrue();
        assertThat(savedCards(true)).isEqualTo(1);
        jdbc.update("DELETE FROM matches WHERE source = 'CRICKETDATA'");
        jdbc.update("DELETE FROM tournaments WHERE id = ?", series);
    }

    @Test
    void adminsRefreshScorecardsUntilTheDaysRequestsAreUsedAndFinalCardsAreFree() throws Exception {
        twoMatches("COMPLETED", "COMPLETED");
        var ids = jdbc.queryForList("SELECT external_id FROM matches WHERE source = 'CRICKETDATA' ORDER BY id", String.class);
        jdbc.update("UPDATE api_usage SET request_count = 50");
        assertThat(scorecards.allowance().refreshesLeft()).isEqualTo(5);

        for (int i = 0; i < 4; i++) {
            STUB.enqueue(200, card(",\"matchEnded\":false", 10));
            assertThat(scorecards.fetchForAdmin(ids.get(0)).available()).isTrue();
        }
        STUB.enqueue(200, card(",\"matchEnded\":true", 10));
        scorecards.fetchForAdmin(ids.get(0));
        assertThat(scorecards.allowance().refreshesLeft()).isZero();

        int requests = STUB.requests().size();
        assertThat(scorecards.fetchForAdmin(ids.get(0)).finalCard()).isTrue();
        mvc.perform(post("/api/v1/admin/integrations/cricketdata/matches/" + ids.get(1) + "/scorecard/sync")
                        .header("Authorization", testUsers.bearer(Role.ADMIN)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("Today's CricketData requests are used up."));
        assertThat(STUB.requests()).hasSize(requests);
    }

    @Test
    void adminRefreshesLeaveRequestsForLiveScores() throws Exception {
        twoMatches("LIVE", "SCHEDULED");
        long series = jdbc.queryForObject("""
                INSERT INTO tournaments (name, format, external_source, external_id) VALUES ('Reserve series', 'T20', 'CRICKETDATA', 'reserve-series')
                ON CONFLICT (external_source, external_id) DO UPDATE SET name = EXCLUDED.name RETURNING id""", Long.class);
        jdbc.update("UPDATE matches SET tournament_id = ? WHERE source = 'CRICKETDATA'", series);
        stateStore.markSeriesDiscoveryDone(java.util.List.of(new SeriesSelector.SeriesSummary(
                "reserve-series", "Reserve series", null, null, null, null)), java.time.Duration.ofHours(24));
        jdbc.update("UPDATE api_usage SET request_count = 65"); // 25 of the 90 for scores left, 10 of them kept

        assertThat(scorecards.allowance().keptForLiveScores()).isEqualTo(10);
        assertThat(scorecards.allowance().refreshesLeft()).isEqualTo(1);
        jdbc.update("DELETE FROM matches WHERE source = 'CRICKETDATA'");
        jdbc.update("DELETE FROM tournaments WHERE id = ?", series);
    }

    private int snapshotCount(long matchId) {
        return jdbc.queryForObject("SELECT count(*) FROM match_events WHERE match_id = ? AND event_type = 'SCORE_SNAPSHOT'",
                Integer.class, matchId);
    }

    @Test
    void adminEndpointsShowStatusAndSync() throws Exception {
        String admin = testUsers.bearer(Role.ADMIN);
        mvc.perform(get("/api/v1/admin/integrations/cricketdata").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.dailyLimit").value(100))
                .andExpect(jsonPath("$.automaticBudget").value(90))
                .andExpect(jsonPath("$.scorecards.refreshesLeft").value(10));
        stateStore.markSeriesDiscoveryDone(java.util.List.of(), java.time.Duration.ofHours(24));
        STUB.enqueue(200, fixture());
        STUB.enqueue(200, "{\"status\":\"success\",\"data\":[]}");
        mvc.perform(post("/api/v1/admin/integrations/cricketdata/sync").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(2));
        mvc.perform(post("/api/v1/admin/integrations/cricketdata/sync")
                        .header("Authorization", testUsers.bearer(Role.USER)))
                .andExpect(status().isForbidden());
        // imported matches are visible through the normal public API, labelled with their source
        mvc.perform(get("/api/v1/matches?source=CRICKETDATA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].source").value("CRICKETDATA"));
    }

    static final String RECORDED_ID = "fc296036-e2ea-4e46-8fc9-ce73269249d8";

    private static String recorded() throws IOException {
        try (var in = CricketDataIntegrationTest.class.getResourceAsStream("/cricketdata/match-info-recorded.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String fixture() throws IOException {
        try (var in = CricketDataIntegrationTest.class.getResourceAsStream("/cricketdata/current-matches.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
