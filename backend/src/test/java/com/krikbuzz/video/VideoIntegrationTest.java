package com.krikbuzz.video;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import com.krikbuzz.support.TestUsers;
import com.krikbuzz.tournament.Tournament;
import com.krikbuzz.tournament.TournamentRepository;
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
    @Autowired MatchRepository matches;
    @Autowired TournamentRepository tournaments;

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

    @Test
    void listsOnlyLiveMatchesThatHaveAStream() throws Exception {
        String admin = testUsers.bearer(Role.ADMIN);
        mvc.perform(put("/api/v1/admin/matches/" + id + "/video").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body("https://youtu.be/dQw4w9WgXcQ", true)))
                .andExpect(status().isOk());
        String mine = "$[?(@.match.id==" + id + ")]";
        mvc.perform(get("/api/v1/matches/streams")).andExpect(status().isOk()).andExpect(jsonPath(mine).isEmpty());
        setStatus(id, MatchStatus.LIVE);
        mvc.perform(get("/api/v1/matches/streams")).andExpect(status().isOk())
                .andExpect(jsonPath(mine + ".attribution").value("Club XI official channel"))
                .andExpect(jsonPath(mine + ".thumbnailUrl").value("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg"));
        setStatus(id, MatchStatus.COMPLETED);
        mvc.perform(get("/api/v1/matches/streams")).andExpect(jsonPath(mine).isEmpty());
    }

    @Test
    void officialLinkIsSharedByTheWholeSeriesAndOnlyOfficialSitesAreAccepted() throws Exception {
        String admin = testUsers.bearer(Role.ADMIN);
        String path = "/api/v1/admin/matches/" + id + "/watch-link";
        String hotstar = "{\"url\":\"https://www.hotstar.com/in/sports/cricket\"}";
        // no series yet
        mvc.perform(put(path).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content(hotstar))
                .andExpect(status().isBadRequest());

        Tournament series = new Tournament();
        series.setName("Watch link series " + id);
        series.setFormat(MatchFormat.T20);
        series = tournaments.save(series);
        long first = id;
        match();
        long second = id;
        for (long m : new long[]{first, second}) {
            Match row = matches.findById(m).orElseThrow();
            row.setTournament(series);
            matches.save(row);
        }
        mvc.perform(put(path).header("Authorization", testUsers.bearer(Role.USER))
                .contentType(MediaType.APPLICATION_JSON).content(hotstar)).andExpect(status().isForbidden());
        for (String bad : new String[]{"https://free-cricket.example/live", "http://www.hotstar.com/in",
                "https://hotstar.com.evil.example/", "https://nothotstar.com/", "javascript:alert(1)"}) {
            mvc.perform(put(path).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"url\":\"" + bad + "\"}")).andExpect(status().isBadRequest());
        }
        mvc.perform(put(path).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON).content(hotstar))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("JioHotstar"));
        mvc.perform(get("/api/v1/matches/" + second + "/video")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.officialLink.name").value("JioHotstar"))
                .andExpect(jsonPath("$.officialLink.url").value("https://www.hotstar.com/in/sports/cricket"));
        mvc.perform(delete(path).header("Authorization", admin)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/matches/" + second + "/video")).andExpect(jsonPath("$.officialLink").doesNotExist());
    }

    private void setStatus(long matchId, MatchStatus status) {
        Match row = matches.findById(matchId).orElseThrow();
        row.setStatus(status);
        matches.save(row);
    }
}
