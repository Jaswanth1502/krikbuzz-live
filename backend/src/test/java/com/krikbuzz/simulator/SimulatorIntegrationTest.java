package com.krikbuzz.simulator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.MatchEvent;
import com.krikbuzz.match.MatchEventRepository;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchEventType;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoringEngine;
import com.krikbuzz.scoring.ScoringEvent;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorDtos.DemoTeamsResponse;
import com.krikbuzz.support.TestUsers;
import com.krikbuzz.user.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Simulator end to end on real PostgreSQL (commits; uses freshly created demo teams per test). */
@SpringBootTest
@AutoConfigureMockMvc
class SimulatorIntegrationTest {

    @Autowired SimulatorService service;
    @Autowired SimulatorRunner runner;
    @Autowired MatchEventStore store;
    @Autowired MatchEventRepository events;
    @Autowired MatchRepository matches;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @Autowired TestUsers testUsers;

    @Test
    void fullT20GeneratesValidCricketAndCompletes() throws Exception {
        long id = newSim(MatchFormat.T20, null, 42L);
        service.start(id);
        var r = service.step(id, 2000);
        assertThat(r.completed()).isTrue();

        var match = matches.findById(id).orElseThrow();
        assertThat(match.getStatus()).isEqualTo(MatchStatus.COMPLETED);
        assertThat(match.getResultText()).matches(".*(won by \\d+ (run|wicket)s?|Match tied)");

        MatchScoreState s = store.currentState(id);
        for (MatchScoreState.Innings in : s.innings) {
            assertThat(in.legalBalls).isLessThanOrEqualTo(120);
            assertThat(in.wickets).isLessThanOrEqualTo(10);
            int batterRuns = in.batters.values().stream().mapToInt(b -> b.runs).sum();
            assertThat(in.runs).isEqualTo(batterRuns + in.extras.total());
            int bowlerBalls = in.bowlers.values().stream().mapToInt(b -> b.legalBalls).sum();
            assertThat(bowlerBalls).isEqualTo(in.legalBalls);
            in.bowlers.values().forEach(b -> assertThat(b.legalBalls).isLessThanOrEqualTo(24));
            int bowlerWkts = in.bowlers.values().stream().mapToInt(b -> b.wickets).sum();
            assertThat(bowlerWkts).isLessThanOrEqualTo(in.wickets);
        }
        assertThat(s.innings.get(1).target).isEqualTo(s.innings.get(0).runs + 1);

        // event log: contiguous sequences, completion event last, replay reproduces the stored state exactly
        List<MatchEvent> log = events.findByMatchIdAndSequenceGreaterThanOrderBySequenceAsc(id, 0);
        for (int i = 0; i < log.size(); i++) assertThat(log.get(i).getSequence()).isEqualTo(i + 1L);
        assertThat(log.get(log.size() - 1).getEventType()).isEqualTo(MatchEventType.MATCH_COMPLETED);
        List<ScoringEvent> scoring = new ArrayList<>();
        for (MatchEvent e : log) {
            if (e.getEventType() == MatchEventType.MATCH_COMPLETED || e.getEventType() == MatchEventType.MATCH_PAUSED
                    || e.getEventType() == MatchEventType.MATCH_RESUMED) continue;
            scoring.add(json.readValue(e.getPayload(), ScoringEvent.class));
        }
        MatchScoreState replayed = ScoringEngine.replay(20, scoring);
        // JSONB reorders object keys, so compare as JSON trees (order-insensitive for objects, strict for arrays)
        JsonNode replayedTree = json.valueToTree(replayed);
        JsonNode storedTree = json.valueToTree(s);
        assertThat(replayedTree).isEqualTo(storedTree);
        assertThat(s.innings.get(0).bowlingOrder).hasSameSizeAs(s.innings.get(0).bowlers.keySet());

        assertThatThrownBy(() -> service.step(id, 1)).hasMessageContaining("COMPLETED");
    }

    @Test
    void manySeedsAllProduceCompleteValidMatches() {
        for (long seed = 1; seed <= 12; seed++) {
            long id = newSim(MatchFormat.CUSTOM, 5, seed);
            service.start(id);
            assertThat(service.step(id, 2000).completed()).as("seed %d", seed).isTrue();
        }
    }

    @Test
    void sameSeedReplaysTheSameMatch() {
        long a = newSim(MatchFormat.CUSTOM, 3, 777L);
        long b = newSim(MatchFormat.CUSTOM, 3, 777L);
        service.start(a);
        service.start(b);
        service.step(a, 2000);
        service.step(b, 2000);
        MatchScoreState sa = store.currentState(a), sb = store.currentState(b);
        for (int i = 0; i < 2; i++) {
            assertThat(sa.innings.get(i).runs).isEqualTo(sb.innings.get(i).runs);
            assertThat(sa.innings.get(i).wickets).isEqualTo(sb.innings.get(i).wickets);
            assertThat(sa.innings.get(i).legalBalls).isEqualTo(sb.innings.get(i).legalBalls);
        }
    }

    @Test
    void concurrentStartsNeverCreateDuplicateTasks() throws Exception {
        long id = newSim(MatchFormat.CUSTOM, 2, 5L, 60000);
        service.start(id);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger created = new AtomicInteger();
        for (int i = 0; i < 8; i++) {
            pool.submit(() -> {
                go.await();
                if (runner.ensureRunning(id)) created.incrementAndGet();
                return null;
            });
        }
        go.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        assertThat(created.get()).isEqualTo(1);
        assertThat(runner.isRunning(id)).isTrue();
        assertThatThrownBy(() -> service.start(id)).hasMessageContaining("already LIVE");
        runner.stop(id);
    }

    @Test
    void runnerAdvancesAndPauseResumeWorkOverHttp() throws Exception {
        String admin = testUsers.bearer(Role.ADMIN);
        long id = newSim(MatchFormat.CUSTOM, 5, 9L, 50);
        mvc.perform(post("/api/v1/admin/simulator/matches/" + id + "/start").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andExpect(jsonPath("$.runnerActive").value(true));
        waitFor(() -> store.lastSequence(id) >= 6);

        mvc.perform(post("/api/v1/admin/simulator/matches/" + id + "/pause").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"))
                .andExpect(jsonPath("$.runnerActive").value(false));
        long pausedAt = store.lastSequence(id);
        Thread.sleep(400);
        assertThat(store.lastSequence(id)).isEqualTo(pausedAt);
        mvc.perform(post("/api/v1/admin/simulator/matches/" + id + "/pause").header("Authorization", admin))
                .andExpect(status().isConflict());

        // manual stepping while paused, then resume
        mvc.perform(post("/api/v1/admin/simulator/matches/" + id + "/step?count=3").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(3));
        mvc.perform(post("/api/v1/admin/simulator/matches/" + id + "/resume").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"));
        long resumedAt = store.lastSequence(id);
        waitFor(() -> store.lastSequence(id) > resumedAt + 3);
        mvc.perform(post("/api/v1/admin/simulator/matches/" + id + "/pause").header("Authorization", admin))
                .andExpect(status().isOk());

        // public replay for reconnecting clients
        String body = mvc.perform(get("/api/v1/matches/" + id + "/events?afterSeq=5&limit=3"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode arr = json.readTree(body);
        assertThat(arr).hasSize(3);
        assertThat(arr.get(0).get("sequence").asLong()).isEqualTo(6);
        mvc.perform(get("/api/v1/matches/" + id + "/state"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state.innings[0].battingTeamId").isNumber());
        mvc.perform(get("/api/v1/matches/999999999/events")).andExpect(status().isNotFound());
        // events log contains the pause/resume control events
        assertThat(events.findByMatchIdAndSequenceGreaterThanOrderBySequenceAsc(id, 0))
                .extracting(MatchEvent::getEventType)
                .contains(MatchEventType.MATCH_PAUSED, MatchEventType.MATCH_RESUMED);
    }

    @Test
    void rejectsUnsupportedOrIncompleteSetups() throws Exception {
        String admin = testUsers.bearer(Role.ADMIN);
        DemoTeamsResponse t = service.createDemoTeams();
        mvc.perform(post("/api/v1/admin/simulator/matches").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("homeTeamId", t.homeTeamId(),
                                "awayTeamId", t.awayTeamId(), "format", "TEST"))))
                .andExpect(status().isBadRequest());
        String teamBody = mvc.perform(post("/api/v1/teams").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Tiny\",\"shortName\":\"TNY\"}"))
                .andReturn().getResponse().getContentAsString();
        long tiny = json.readTree(teamBody).get("id").asLong();
        mvc.perform(post("/api/v1/admin/simulator/matches").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("homeTeamId", t.homeTeamId(),
                                "awayTeamId", tiny, "format", "T20"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("at least 11")));
        mvc.perform(post("/api/v1/admin/simulator/demo-teams").header("Authorization", testUsers.bearer(Role.USER)))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ helpers

    private long newSim(MatchFormat format, Integer overs, Long seed) {
        return newSim(format, overs, seed, 3000);
    }

    private long newSim(MatchFormat format, Integer overs, Long seed, int interval) {
        DemoTeamsResponse t = service.createDemoTeams();
        return service.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), format, overs, "Test Ground",
                null, null, seed, interval));
    }

    private static void waitFor(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("Condition not met within 10s");
            Thread.sleep(25);
        }
    }
}
