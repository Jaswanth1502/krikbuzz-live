package com.krikbuzz.player;

import com.krikbuzz.player.PlayerDtos.PlayerResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Imports the real bundled files, so a broken or missing data file fails the build. */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PlayerDirectoryIntegrationTest {

    @Autowired PlayerDirectoryImporter importer;
    @Autowired PlayerService players;
    @Autowired PlayerStatsService stats;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @BeforeAll
    void load() {
        removeDirectory();
        assertThat(importer.importIfChanged()).isTrue();
    }

    @AfterAll
    void removeDirectory() {
        jdbc.update("DELETE FROM players WHERE external_source = 'CRICSHEET'");
        jdbc.update("DELETE FROM data_imports");
    }

    private List<String> names(String query) {
        return players.search(query, PageRequest.of(0, 5)).map(PlayerResponse::fullName).getContent();
    }

    @ParameterizedTest
    @CsvSource({"virat kohli,Virat Kohli", "Kohli,Virat Kohli", "V Kohli,Virat Kohli", "kohli virat,Virat Kohli",
            "MS Dhoni,MS Dhoni", "M.S. Dhoni,MS Dhoni", "Mahendra Singh Dhoni,MS Dhoni", "Rohit Sharma,Rohit Sharma",
            "Suryakumar Yadav,Suryakumar Yadav", "Smriti Mandhana,Smriti Mandhana", "Ben Stokes,Ben Stokes",
            "misbah ul haq,Misbah-ul-Haq", "Rashid Khan,Rashid Khan", "Sachin Tendulkar,Sachin Tendulkar"})
    void findsRealCricketersFirstByTheNamesFansType(String typed, String expected) {
        assertThat(names(typed)).startsWith(expected);
    }

    @Test
    void aFullNameFindsAPlayerWhoIsStoredWithInitialsOnly() {
        jdbc.update("INSERT INTO players (external_source, external_id, full_name) VALUES ('CRICSHEET', 'test-1', 'ZQ Testsurname')");
        assertThat(names("Zubin Testsurname")).containsExactly("ZQ Testsurname");
        assertThat(names("Arun Testsurname")).isEmpty();
    }

    @Test
    void nonsenseAndWildcardsFindNobody() {
        assertThat(names("zzzqqqxx")).isEmpty();
        assertThat(names("%")).isEmpty();
    }

    @Test
    void careerTotalsAreServedWithTheirSource() throws Exception {
        long id = players.search("Virat Kohli", PageRequest.of(0, 1)).getContent().getFirst().id();
        var careers = stats.careers(id);
        assertThat(careers).extracting(PlayerStatsService.Career::format).startsWith("TEST", "ODI", "T20I", "IPL");
        var test = careers.getFirst();
        // finished Test career (retired 2025), so newer data files do not change it
        assertThat(test.matches()).isEqualTo(123);
        assertThat(test.batting().runs()).isEqualTo(9230);
        assertThat(test.batting().highest()).isEqualTo("254*");
        assertThat(test.batting().hundreds()).isEqualTo(30);
        assertThat(test.batting().average()).isEqualTo(46.85);
        mvc.perform(get("/api/v1/players/" + id + "/stats")).andExpect(status().isOk())
                .andExpect(jsonPath("$.careers[0].format").value("TEST"))
                .andExpect(jsonPath("$.dataNote").value(containsString("Cricsheet")));
        mvc.perform(get("/api/v1/players/" + id)).andExpect(jsonPath("$.cricinfoId").value("253802"))
                .andExpect(jsonPath("$.country").value("India"));
        mvc.perform(get("/api/v1/players/" + id + "/projection")).andExpect(jsonPath("$.available").value(false));
    }

    @Test
    void theSameFilesAreImportedOnlyOnceAndIdsSurviveAReimport() {
        assertThat(importer.importIfChanged()).isFalse();
        long before = players.search("Virat Kohli", PageRequest.of(0, 1)).getContent().getFirst().id();
        jdbc.update("UPDATE data_imports SET checksum = 'older'");
        assertThat(importer.importIfChanged()).isTrue();
        assertThat(players.search("Virat Kohli", PageRequest.of(0, 1)).getContent().getFirst().id()).isEqualTo(before);
    }
}
