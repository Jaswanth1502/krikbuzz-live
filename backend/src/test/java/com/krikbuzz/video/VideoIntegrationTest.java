package com.krikbuzz.video;

import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import com.krikbuzz.support.TestUsers;
import com.krikbuzz.user.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class VideoIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired SimulatorService simulator;
    @Autowired TestUsers testUsers;

    long id;

    @BeforeEach
    void match() {
        var t = simulator.createDemoTeams();
        id = simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.CUSTOM, 2,
                null, null, null, 1L, 60000));
    }

    private String body(String url, boolean confirmed) {
        return "{\"url\":\"" + url + "\",\"attribution\":\"Club XI official channel\",\"rightsConfirmed\":" + confirmed + "}";
    }

    @Test
    void noStreamUntilAnAdminAttachesOne() throws Exception {
        mvc.perform(get("/api/v1/matches/" + id + "/video")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.stream").doesNotExist());
        mvc.perform(get("/api/v1/matches/99999999/video")).andExpect(status().isNotFound());
    }

    @Test
    void adminAttachesAYouTubeLiveStreamThenRemovesIt() throws Exception {
        String admin = testUsers.bearer(Role.ADMIN);
        mvc.perform(put("/api/v1/admin/matches/" + id + "/video").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body("https://www.youtube.com/live/dQw4w9WgXcQ", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("YOUTUBE"))
                .andExpect(jsonPath("$.rightsConfirmedBy").isNumber());
        mvc.perform(get("/api/v1/matches/" + id + "/video")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.stream.kind").value("YOUTUBE"))
                .andExpect(jsonPath("$.stream.embedUrl").value("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
                .andExpect(jsonPath("$.stream.attribution").value("Club XI official channel"));
        // replacing the stream keeps one row per match
        mvc.perform(put("/api/v1/admin/matches/" + id + "/video").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body("https://cdn.example.com/live/index.m3u8", true)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("HLS"));
        mvc.perform(delete("/api/v1/admin/matches/" + id + "/video").header("Authorization", admin))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/matches/" + id + "/video")).andExpect(jsonPath("$.available").value(false));
    }

    @Test
    void refusesUnconfirmedRightsBadLinksAndNonAdmins() throws Exception {
        String admin = testUsers.bearer(Role.ADMIN);
        mvc.perform(put("/api/v1/admin/matches/" + id + "/video").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body("https://youtu.be/dQw4w9WgXcQ", false)))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/admin/matches/" + id + "/video").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body("https://some-site.example/watch/123", true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Use a YouTube link or an HLS playlist link ending in .m3u8."));
        mvc.perform(put("/api/v1/admin/matches/" + id + "/video").header("Authorization", testUsers.bearer(Role.USER))
                        .contentType(MediaType.APPLICATION_JSON).content(body("https://youtu.be/dQw4w9WgXcQ", true)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/matches/" + id + "/video")).andExpect(jsonPath("$.available").value(false));
    }
}
