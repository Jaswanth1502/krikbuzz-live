package com.krikbuzz.match;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.support.TestUsers;
import com.krikbuzz.user.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Teams, players, tournaments and matches through the real HTTP + security + DB stack. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CatalogIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestUsers testUsers;
    @Autowired MatchRepository matchRepository;

    String admin;
    String user;

    @BeforeEach
    void tokens() {
        admin = testUsers.bearer(Role.ADMIN);
        user = testUsers.bearer(Role.USER);
    }

    @Test
    void writesNeedAdminReadsArePublic() throws Exception {
        Map<String, Object> team = Map.of("name", "Chennai Kings", "shortName", "ck");
        send(post("/api/v1/teams"), null, team).andExpect(status().isUnauthorized());
        send(post("/api/v1/teams"), user, team).andExpect(status().isForbidden());
        long id = createTeam("Chennai Kings", "ck");
        mvc.perform(get("/api/v1/teams/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortName").value("CK"));
        mvc.perform(get("/api/v1/teams?q=chennai")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Chennai Kings"));
    }

    @Test
    void teamValidationAndNotFound() throws Exception {
        send(post("/api/v1/teams"), admin, Map.of("name", "", "shortName", "x!"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.shortName").exists());
        mvc.perform(get("/api/v1/teams/999999999")).andExpect(status().isNotFound());
    }

    @Test
    void playersBelongToTeamsAndTeamDeleteIsBlockedWhileTheyDo() throws Exception {
        long team = createTeam("Mumbai Waves", "MW");
        long player = id(send(post("/api/v1/players"), admin, Map.of("fullName", "Arjun Rao", "teamId", team, "role", "BATTER"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.teamShortName").value("MW")));
        mvc.perform(get("/api/v1/teams/" + team + "/players"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fullName").value("Arjun Rao"));
        send(post("/api/v1/players"), admin, Map.of("fullName", "Ghost", "teamId", 999999999))
                .andExpect(status().isNotFound());
        send(delete("/api/v1/teams/" + team), admin, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Team still has players; move or delete them first"));
        send(delete("/api/v1/players/" + player), admin, null).andExpect(status().isNoContent());
        send(delete("/api/v1/teams/" + team), admin, null).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/teams/" + team)).andExpect(status().isNotFound());
    }

    @Test
    void createsSimulatedMatchWithResolvedOvers() throws Exception {
        long home = createTeam("Home XI", "HOM");
        long away = createTeam("Away XI", "AWY");
        long tournament = id(send(post("/api/v1/tournaments"), admin,
                Map.of("name", "Demo Cup", "format", "T20", "startDate", "2026-12-01", "endDate", "2026-12-31"))
                .andExpect(status().isCreated()));

        Map<String, Object> req = new HashMap<>(Map.of("homeTeamId", home, "awayTeamId", away, "format", "T20",
                "tournamentId", tournament, "venue", "Demo Ground"));
        send(post("/api/v1/matches"), admin, req)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("SIMULATED"))
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.oversPerInnings").value(20))
                .andExpect(jsonPath("$.homeTeam.shortName").value("HOM"))
                .andExpect(jsonPath("$.tournament.name").value("Demo Cup"));

        mvc.perform(get("/api/v1/matches?status=SCHEDULED&source=SIMULATED&sort=id,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.venue == 'Demo Ground')]").exists());
        mvc.perform(get("/api/v1/matches?status=LIVE&source=SIMULATED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.venue == 'Demo Ground')]").doesNotExist());
    }

    @Test
    void rejectsInvalidMatches() throws Exception {
        long home = createTeam("Solo", "SOL");
        long away = createTeam("Other", "OTH");
        send(post("/api/v1/matches"), admin, Map.of("homeTeamId", home, "awayTeamId", home, "format", "T20"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("A team cannot play itself"));
        send(post("/api/v1/matches"), admin, Map.of("homeTeamId", home, "awayTeamId", away, "format", "T20",
                "oversPerInnings", 10))
                .andExpect(status().isBadRequest());
        send(post("/api/v1/matches"), admin, Map.of("homeTeamId", home, "awayTeamId", away, "format", "CUSTOM"))
                .andExpect(status().isBadRequest());
        send(post("/api/v1/matches"), admin, Map.of("homeTeamId", home, "awayTeamId", away, "format", "BOGUS"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyScheduledMatchesCanBeEditedOrDeleted() throws Exception {
        long home = createTeam("Edit Home", "EH");
        long away = createTeam("Edit Away", "EA");
        Map<String, Object> req = Map.of("homeTeamId", home, "awayTeamId", away, "format", "CUSTOM", "oversPerInnings", 5);
        long matchId = id(send(post("/api/v1/matches"), admin, req));

        send(put("/api/v1/matches/" + matchId), admin,
                Map.of("homeTeamId", home, "awayTeamId", away, "format", "CUSTOM", "oversPerInnings", 6))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.oversPerInnings").value(6));

        Match m = matchRepository.findById(matchId).orElseThrow();
        m.setStatus(MatchStatus.LIVE);
        matchRepository.flush();

        send(put("/api/v1/matches/" + matchId), admin, req).andExpect(status().isConflict());
        send(delete("/api/v1/matches/" + matchId), admin, null).andExpect(status().isConflict());
    }

    // ---------------------------------------------------------------- helpers

    private long createTeam(String name, String shortName) throws Exception {
        return id(send(post("/api/v1/teams"), admin, Map.of("name", name, "shortName", shortName))
                .andExpect(status().isCreated()));
    }

    private ResultActions send(MockHttpServletRequestBuilder req, String bearer, Object body) throws Exception {
        if (bearer != null) req.header("Authorization", bearer);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(req);
    }

    private long id(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
}
