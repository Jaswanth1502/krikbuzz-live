package com.krikbuzz.prediction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.auth.TokenService;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import com.krikbuzz.support.TestUsers;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Submission, locking at start, settlement at completion and leaderboard ranking, end to end. */
@SpringBootTest
@AutoConfigureMockMvc
class PredictionIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestUsers testUsers;
    @Autowired TokenService tokens;
    @Autowired SimulatorService simulator;
    @Autowired MatchEventStore store;
    @Autowired MatchRepository matches;
    @Autowired PredictionRepository predictions;

    @Test
    void fullPredictionLifecycle() throws Exception {
        var teams = simulator.createDemoTeams();
        long matchId = simulator.create(new CreateSimulationRequest(teams.homeTeamId(), teams.awayTeamId(),
                MatchFormat.CUSTOM, 5, null, null, null, 4242L, 60000));
        var cfg = simulator.config(matchId);

        User alice = testUsers.create(Role.USER);
        User bob = testUsers.create(Role.USER);
        String a = bearer(alice), b = bearer(bob);

        // anonymous cannot predict; invalid values are rejected
        submit(null, matchId, "MATCH_WINNER", teams.homeTeamId()).andExpect(status().isUnauthorized());
        submit(a, matchId, "MATCH_WINNER", 999999).andExpect(status().isBadRequest());
        submit(a, matchId, "TOP_SCORER", 999999).andExpect(status().isBadRequest());
        submit(a, matchId, "FIRST_INNINGS_SCORE", "lots").andExpect(status().isBadRequest());

        // both predict; alice changes her mind before the start (upsert, not duplicate)
        submit(a, matchId, "MATCH_WINNER", teams.awayTeamId()).andExpect(status().isOk());
        submit(a, matchId, "MATCH_WINNER", teams.homeTeamId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"));
        submit(b, matchId, "MATCH_WINNER", teams.awayTeamId()).andExpect(status().isOk());
        submit(a, matchId, "TOP_SCORER", cfg.getHomeXi().get(0)).andExpect(status().isOk());
        submit(b, matchId, "FIRST_INNINGS_SCORE", 45).andExpect(status().isOk());
        mvc.perform(get("/api/v1/matches/" + matchId + "/predictions/me").header("Authorization", a))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/matches/" + matchId + "/predictions/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/matches/" + matchId + "/predictions/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open").value(true))
                .andExpect(jsonPath("$.matchWinner.length()").value(2));

        // start locks everything
        simulator.start(matchId);
        submit(a, matchId, "MATCH_WINNER", teams.awayTeamId()).andExpect(status().isConflict());
        assertThat(predictions.findByUserIdAndMatchId(alice.getId(), matchId))
                .allSatisfy(p -> {
                    assertThat(p.getStatus()).isEqualTo(PredictionStatus.LOCKED);
                    assertThat(p.getLockedAt()).isNotNull();
                });

        // completion settles and feeds the leaderboard
        simulator.step(matchId, 2000);
        var match = matches.findById(matchId).orElseThrow();
        MatchScoreState s = store.currentState(matchId);
        var outcome = PredictionScoring.Outcome.fromState(match.getWinner() == null ? null : match.getWinner().getId(),
                s.result.winnerTeamId() == null, s);
        int expectedA = 0, expectedB = 0;
        for (Prediction p : predictions.findByUserIdAndMatchId(alice.getId(), matchId)) {
            assertThat(p.getStatus()).isIn(PredictionStatus.WON, PredictionStatus.LOST, PredictionStatus.VOID);
            assertThat(p.getSettledAt()).isNotNull();
            assertThat(p.getPointsAwarded())
                    .isEqualTo(PredictionScoring.settle(p.getPredictionType(), p.getPredictedValue(), outcome).points());
            expectedA += p.getPointsAwarded();
        }
        for (Prediction p : predictions.findByUserIdAndMatchId(bob.getId(), matchId)) expectedB += p.getPointsAwarded();

        String board = mvc.perform(get("/api/v1/leaderboard?scope=MATCH&ref=" + matchId).header("Authorization", a))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode root = json.readTree(board);
        Map<Long, JsonNode> rows = new HashMap<>();
        root.get("rows").forEach(r -> rows.put(r.get("userId").asLong(), r));
        assertThat(rows.get(alice.getId()).get("points").asInt()).isEqualTo(expectedA);
        assertThat(rows.get(bob.getId()).get("points").asInt()).isEqualTo(expectedB);
        assertThat(root.get("me").get("userId").asLong()).isEqualTo(alice.getId());
        long rankA = rows.get(alice.getId()).get("rank").asLong(), rankB = rows.get(bob.getId()).get("rank").asLong();
        if (expectedA > expectedB) assertThat(rankA).isLessThan(rankB);
        if (expectedA == expectedB) assertThat(rankA).isEqualTo(rankB);

        mvc.perform(get("/api/v1/users/me/predictions").header("Authorization", b))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));
        mvc.perform(get("/api/v1/leaderboard?scope=GLOBAL")).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows").isArray());
        mvc.perform(get("/api/v1/leaderboard?scope=MATCH")).andExpect(status().isBadRequest());
    }

    private String bearer(User u) {
        return "Bearer " + tokens.issueAccessToken(u).token();
    }

    private ResultActions submit(String bearer, long matchId, String type, Object value) throws Exception {
        var req = put("/api/v1/matches/" + matchId + "/predictions/" + type).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("value", String.valueOf(value))));
        if (bearer != null) req.header("Authorization", bearer);
        return mvc.perform(req);
    }
}
