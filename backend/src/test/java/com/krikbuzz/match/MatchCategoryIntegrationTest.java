package com.krikbuzz.match;

import com.krikbuzz.integration.cricket.ProviderMatch;
import com.krikbuzz.integration.cricket.ProviderMatchImporter;
import com.krikbuzz.team.Team;
import com.krikbuzz.team.TeamRepository;
import com.krikbuzz.tournament.Tournament;
import com.krikbuzz.tournament.TournamentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MatchCategoryIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired MatchRepository matches;
    @Autowired TeamRepository teams;
    @Autowired TournamentRepository tournaments;
    @Autowired ProviderMatchImporter importer;
    @Autowired MatchCategoryBackfill backfill;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void cleanup() {
        jdbc.update("DELETE FROM matches WHERE external_id LIKE 'cat-test-%'");
        jdbc.update("DELETE FROM tournaments WHERE external_id LIKE 'cat-tr-%'");
        jdbc.update("DELETE FROM teams WHERE external_id LIKE 'cat-tm-%'");
    }

    private Team saveTeam(String name, String shortName, String extId) {
        Team t = new Team();
        t.setName(name);
        t.setShortName(shortName);
        t.setExternalSource("CRICKETDATA");
        t.setExternalId(extId);
        return teams.save(t);
    }

    private Tournament saveTournament(String name, MatchFormat format, String extId) {
        Tournament tr = new Tournament();
        tr.setName(name);
        tr.setFormat(format);
        tr.setExternalSource("CRICKETDATA");
        tr.setExternalId(extId);
        return tournaments.save(tr);
    }

    private Match saveMatch(String extId, Team home, Team away, Tournament tr, MatchFormat format,
                            MatchStatus status, MatchCategory category, Instant start) {
        Match m = new Match();
        m.setSource(MatchSource.CRICKETDATA);
        m.setExternalId(extId);
        m.setHomeTeam(home);
        m.setAwayTeam(away);
        m.setTournament(tr);
        m.setFormat(format);
        m.setStatus(status);
        m.setCategory(category);
        m.setScheduledStart(start);
        return matches.save(m);
    }

    @Test
    void filtersByCategoryAndReturnsByCategoryTotals() throws Exception {
        Team ind = saveTeam("India", "IND", "cat-tm-ind");
        Team aus = saveTeam("Australia", "AUS", "cat-tm-aus");
        Team sss = saveTeam("Sydney Sixers", "SS", "cat-tm-ss");
        Team brh = saveTeam("Brisbane Heat", "BH", "cat-tm-bh");
        Team indW = saveTeam("India Women", "INDW", "cat-tm-indw");
        Team ausW = saveTeam("Australia Women", "AUSW", "cat-tm-ausw");

        Tournament bbl = saveTournament("Big Bash League 2026-27", MatchFormat.T20, "cat-tr-bbl");

        saveMatch("cat-test-int-1", ind, aus, null, MatchFormat.T20, MatchStatus.LIVE,
                MatchCategory.INTERNATIONAL, Instant.parse("2026-12-26T10:00:00Z"));
        saveMatch("cat-test-lgs-1", sss, brh, bbl, MatchFormat.T20, MatchStatus.SCHEDULED,
                MatchCategory.LEAGUES, Instant.parse("2026-12-27T10:00:00Z"));
        saveMatch("cat-test-wmn-1", indW, ausW, null, MatchFormat.T20, MatchStatus.COMPLETED,
                MatchCategory.WOMEN, Instant.parse("2026-12-25T10:00:00Z"));

        mvc.perform(get("/api/v1/matches?category=LEAGUES&q=Sixers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].category").value("LEAGUES"));

        mvc.perform(get("/api/v1/matches/by-category?perCategory=6").param("q", "Australia"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].category").value("INTERNATIONAL"))
                .andExpect(jsonPath("$[0].total").value(1))
                .andExpect(jsonPath("$[1].category").value("LEAGUES"))
                .andExpect(jsonPath("$[1].total").value(0))
                .andExpect(jsonPath("$[2].category").value("DOMESTIC"))
                .andExpect(jsonPath("$[3].category").value("WOMEN"))
                .andExpect(jsonPath("$[3].total").value(1))
                .andExpect(jsonPath("$[4].category").value("OTHER"));

        mvc.perform(get("/api/v1/matches/by-category?perCategory=0&q=Australia"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].total").value(1))
                .andExpect(jsonPath("$[0].matches.length()").value(0));
    }

    @Test
    void ordersLiveFirstAcrossTwoPages() throws Exception {
        Team a = saveTeam("Alpha Cat", "ALP", "cat-tm-a");
        Team b = saveTeam("Beta Cat", "BET", "cat-tm-b");
        Tournament tr = saveTournament("Big Bash League Test", MatchFormat.T20, "cat-tr-lf");

        Match doneOld = saveMatch("cat-test-done-old", a, b, tr, MatchFormat.T20, MatchStatus.COMPLETED,
                MatchCategory.LEAGUES, Instant.parse("2026-12-20T10:00:00Z"));
        Match doneNew = saveMatch("cat-test-done-new", a, b, tr, MatchFormat.T20, MatchStatus.COMPLETED,
                MatchCategory.LEAGUES, Instant.parse("2026-12-24T10:00:00Z"));
        Match schedLate = saveMatch("cat-test-sched-late", a, b, tr, MatchFormat.T20, MatchStatus.SCHEDULED,
                MatchCategory.LEAGUES, Instant.now().plus(3, ChronoUnit.DAYS));
        Match schedSoon = saveMatch("cat-test-sched-soon", a, b, tr, MatchFormat.T20, MatchStatus.SCHEDULED,
                MatchCategory.LEAGUES, Instant.now().plus(1, ChronoUnit.DAYS));
        // the feed never sent a result for this one, so it must not lead the upcoming matches
        Match schedStale = saveMatch("cat-test-sched-stale", a, b, tr, MatchFormat.T20, MatchStatus.SCHEDULED,
                MatchCategory.LEAGUES, Instant.now().minus(5, ChronoUnit.DAYS));
        Match live = saveMatch("cat-test-live", a, b, tr, MatchFormat.T20, MatchStatus.LIVE,
                MatchCategory.LEAGUES, Instant.parse("2026-12-26T08:00:00Z"));

        // Page 0 (size 3): live, schedSoon, schedLate
        mvc.perform(get("/api/v1/matches?category=LEAGUES&liveFirst=true&q=Alpha Cat&page=0&size=3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(6))
                .andExpect(jsonPath("$.content[0].id").value(live.getId()))
                .andExpect(jsonPath("$.content[1].id").value(schedSoon.getId()))
                .andExpect(jsonPath("$.content[2].id").value(schedLate.getId()));

        // Page 1 (size 3): doneNew, doneOld, schedStale
        mvc.perform(get("/api/v1/matches?category=LEAGUES&liveFirst=true&q=Alpha Cat&page=1&size=3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(3))
                .andExpect(jsonPath("$.content[2].id").value(schedStale.getId()))
                .andExpect(jsonPath("$.content[0].id").value(doneNew.getId()))
                .andExpect(jsonPath("$.content[1].id").value(doneOld.getId()));
    }

    @Test
    void importerSetsCategoryAndBackfillIsIdempotent() {
        ProviderMatch pm = new ProviderMatch(
                "CRICKETDATA", "cat-test-imp-1",
                "Sydney Sixers vs Brisbane Heat, Match 1, Big Bash League 2026-27",
                MatchFormat.T20, "Match not started", "SCG",
                Instant.parse("2026-12-28T08:00:00Z"),
                List.of("Sydney Sixers", "Brisbane Heat"),
                List.of(), false, false, null, null, null,
                "cat-tr-imp", "Big Bash League 2026-27", List.of());

        var res = importer.importAll(List.of(pm));
        assertThat(res.created()).isEqualTo(1);
        Match imported = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, "cat-test-imp-1").orElseThrow();
        assertThat(imported.getCategory()).isEqualTo(MatchCategory.LEAGUES);

        // Corrupt category to OTHER and verify backfill fixes it once, then returns 0
        imported.setCategory(MatchCategory.OTHER);
        matches.save(imported);

        int firstRun = backfill.reclassifyCricketDataMatches();
        assertThat(firstRun).isGreaterThanOrEqualTo(1);
        assertThat(matches.findById(imported.getId()).orElseThrow().getCategory()).isEqualTo(MatchCategory.LEAGUES);

        int secondRun = backfill.reclassifyCricketDataMatches();
        assertThat(secondRun).isZero();
    }
}
