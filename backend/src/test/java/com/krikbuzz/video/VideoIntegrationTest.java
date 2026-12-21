package com.krikbuzz.video;

import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class VideoIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired SimulatorService simulator;

    @Test
    void placeholderNeverOffersAStream() throws Exception {
        var t = simulator.createDemoTeams();
        long id = simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.CUSTOM, 2,
                null, null, null, 1L, 60000));
        mvc.perform(get("/api/v1/matches/" + id + "/video")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.provider").value("none"))
                .andExpect(jsonPath("$.stream").doesNotExist());
        mvc.perform(get("/api/v1/matches/99999999/video")).andExpect(status().isNotFound());
    }
}
