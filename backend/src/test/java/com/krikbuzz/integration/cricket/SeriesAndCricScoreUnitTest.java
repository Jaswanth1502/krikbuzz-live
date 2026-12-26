package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SeriesAndCricScoreUnitTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void choosesSeniorIndiaFirstThenBigTeamsThenLeagues() {
        LocalDate today = LocalDate.of(2026, 12, 26);
        List<SeriesSelector.SeriesSummary> candidates = List.of(
                SeriesSelector.summary("soft", "Indian Softball Cricket League 2026", "2026-11-25", "Dec 30", today),
                SeriesSelector.summary("a", "India A tour of New Zealand, 2026", "2026-12-20", "Dec 30", today),
                SeriesSelector.summary("bbl", "Big Bash League 2026-27", "2026-12-12", "Jan 26", today),
                SeriesSelector.summary("engsa", "England tour of South Africa, 2026-27", "2026-12-20", "Jan 05", today),
                SeriesSelector.summary("slind", "Sri Lanka tour of India, 2026", "2026-12-13", "Dec 27", today),
                SeriesSelector.summary("indwsa", "India Women tour of South Africa, 2026", "2026-12-09", "Dec 30", today),
                SeriesSelector.summary("zimb", "Zimbabwe tour of India, 2027", "2027-01-03", "Jan 09", today),
                SeriesSelector.summary("old", "India tour of Ireland, 2026", "2026-06-26", "Jun 28", today),
                SeriesSelector.summary("far", "Australia tour of India, 2027", "2027-01-21", "Mar 03", today)
        );

        List<SeriesSelector.SeriesSummary> selected = SeriesSelector.selectTop(candidates, today, 10);
        // "old" (Jun) and "far" (Jan 21 > Dec 26 + 14d = Jan 9) excluded; both "soft" and "a" are priority 4 (sorted by startDate)
        assertThat(selected).extracting(SeriesSelector.SeriesSummary::id)
                .containsExactly("indwsa", "slind", "zimb", "engsa", "bbl", "soft", "a");
    }

    @Test
    void handlesIncompleteAndNullDatesWithoutCrashing() {
        LocalDate today = LocalDate.of(2026, 12, 26);
        var noStart = SeriesSelector.summary("s1", "Uzbekistan tour of Thailand, 2026", null, "Dec 25", today);
        assertThat(noStart.startDate()).isNull();
        assertThat(noStart.endDate()).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(SeriesSelector.overlapsWindow(noStart, today.minusDays(7), today.plusDays(14))).isTrue();

        var wrapYear = SeriesSelector.summary("s2", "Big Bash League 2026-27", "2026-12-12", "Jan 26", today);
        assertThat(wrapYear.endDate()).isEqualTo(LocalDate.of(2027, 1, 26));

        var bothNull = SeriesSelector.summary("s3", "Mystery Series", null, null, today);
        assertThat(SeriesSelector.overlapsWindow(bothNull, today.minusDays(7), today.plusDays(14))).isFalse();

        var garbage = SeriesSelector.summary("s4", "Bad Dates", "not-a-date", "also-bad", today);
        assertThat(garbage.startDate()).isNull();
        assertThat(garbage.endDate()).isNull();
    }

    @Test
    void parsesTwoInningsTestScoresAndMalformedScoresSafely() throws Exception {
        String json = """
                [
                  {
                    "id": "m-test-1",
                    "t1": "Australia [AUS]",
                    "t2": "New Zealand [NZ]",
                    "t1s": "250/10 (78.2) & 120/3 (35)",
                    "t2s": "210/10 (65.4)",
                    "ms": "live",
                    "status": "Day 3: Tea",
                    "series": "New Zealand tour of Australia, 2026-27"
                  },
                  {
                    "id": "m-bad-score",
                    "t1": "Alpha [ALP]",
                    "t2": "Beta [BET]",
                    "t1s": "not-a-score",
                    "t2s": "",
                    "ms": "fixture",
                    "status": "Day 1: Stumps",
                    "series": "Sample Series"
                  }
                ]
                """;
        var entries = CricScoreParser.parseAll(mapper.readTree(json));
        assertThat(entries).hasSize(2);

        var test = entries.get(0);
        assertThat(test.team1()).isEqualTo("Australia");
        assertThat(test.team2()).isEqualTo("New Zealand");
        assertThat(test.started()).isTrue();
        assertThat(test.ended()).isFalse();
        assertThat(test.scores()).hasSize(3);
        assertThat(test.scores().get(0)).isEqualTo(new ProviderMatch.InningsScore("Australia Inning 1", 250, 10, "78.2"));
        assertThat(test.scores().get(1)).isEqualTo(new ProviderMatch.InningsScore("Australia Inning 2", 120, 3, "35"));
        assertThat(test.scores().get(2)).isEqualTo(new ProviderMatch.InningsScore("New Zealand Inning 1", 210, 10, "65.4"));

        var bad = entries.get(1);
        assertThat(bad.scores()).isEmpty();
        assertThat(bad.started()).isFalse();
    }
}
