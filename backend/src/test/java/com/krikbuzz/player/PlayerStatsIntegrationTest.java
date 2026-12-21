package com.krikbuzz.player;

import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PlayerStatsIntegrationTest {

    @Autowired SimulatorService simulator;
    @Autowired MatchEventStore store;
    @Autowired PlayerStatsService stats;
    @Autowired MockMvc mvc;

    @Test
    void careerStatsAgreeWithTheMatchScorecard() throws Exception {
        var t = simulator.createDemoTeams(); // fresh players: their career is exactly this match
        long id = simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.T20, null,
                null, null, null, 99L, 60000));
        simulator.start(id);
        simulator.step(id, 2000);
        MatchScoreState s = store.currentState(id);
        for (MatchScoreState.Innings in : s.innings) {
            for (Map.Entry<Long, MatchScoreState.BatterStats> e : in.batters.entrySet()) {
                var c = stats.stats(e.getKey()).batting();
                assertThat(c.runs()).as("runs of %d", e.getKey()).isEqualTo(e.getValue().runs);
                assertThat(c.balls()).as("balls of %d", e.getKey()).isEqualTo(e.getValue().balls);
                assertThat(c.fours()).isEqualTo(e.getValue().fours);
                assertThat(c.sixes()).isEqualTo(e.getValue().sixes);
                assertThat(c.outs()).isEqualTo(e.getValue().out ? 1 : 0);
            }
            for (Map.Entry<Long, MatchScoreState.BowlerStats> e : in.bowlers.entrySet()) {
                var c = stats.stats(e.getKey()).bowling();
                assertThat(c.balls()).isEqualTo(e.getValue().legalBalls);
                assertThat(c.runs()).as("runs conceded by %d", e.getKey()).isEqualTo(e.getValue().runsConceded);
                assertThat(c.wickets()).isEqualTo(e.getValue().wickets);
            }
        }
        long anyBatter = s.innings.getFirst().battingOrder.getFirst();
        mvc.perform(get("/api/v1/players/" + anyBatter + "/stats")).andExpect(status().isOk())
                .andExpect(jsonPath("$.matches").value(1))
                .andExpect(jsonPath("$.recentBatting.length()").value(1));
        mvc.perform(get("/api/v1/players/" + anyBatter + "/projection")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        mvc.perform(get("/api/v1/players/99999999/stats")).andExpect(status().isNotFound());
    }
}
