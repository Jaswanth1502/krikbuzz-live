package com.krikbuzz.ai;

import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import com.krikbuzz.support.TestUsers;
import com.krikbuzz.user.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Without GEMINI_API_KEY the AI endpoints say so (503) and everything else keeps working. */
@SpringBootTest
@AutoConfigureMockMvc
class AiNotConfiguredIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired TestUsers testUsers;
    @Autowired SimulatorService simulator;

    @Test
    void aiEndpointsReport503AndChatStillWorks() throws Exception {
        var t = simulator.createDemoTeams();
        long id = simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.CUSTOM, 2,
                null, null, null, 3L, 60000));
        String user = testUsers.bearer(Role.USER);
        mvc.perform(get("/api/v1/ai/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false));
        mvc.perform(post("/api/v1/matches/" + id + "/ask").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"Who is winning?\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.aiError").value("NOT_CONFIGURED"));
        mvc.perform(post("/api/v1/matches/" + id + "/ai/insights").header("Authorization", user))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/v1/matches/" + id + "/ai/commentary")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/v1/matches/" + id + "/chat").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Good game\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("VISIBLE"));
    }
}
