package com.krikbuzz.match;

import com.krikbuzz.scoring.ScoreSnapshot;
import com.krikbuzz.team.Team;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SnapshotInningsTest {

    private final Team india = team(1L, "India");
    private final Team sriLanka = team(2L, "Sri Lanka");
    private Match match;

    @BeforeEach
    void setUp() {
        match = new Match();
        match.setHomeTeam(india);
        match.setAwayTeam(sriLanka);
    }

    @Test
    void sideThatScoredFirstBattedFirstWhateverTheLineOrder() {
        var first = snap(line("Sri Lanka Inning 1", 14, 0, "2"));
        var both = snap(line("India Inning 1", 11, 0, "1.3"), line("Sri Lanka Inning 1", 164, 7, "20"));
        assertThat(SnapshotInnings.firstBattingTeamId(match, List.of(first, both))).isEqualTo(2L);
        assertThat(SnapshotInnings.scores(match, both).get(1L)).isEqualTo(new SnapshotInnings.Score(11, 0, 9));
    }

    @Test
    void tossWinsThenResultTextIsTheLastResort() {
        var both = snap(line("India Inning 1", 165, 3, "18"), line("Sri Lanka Inning 1", 164, 7, "20"));
        assertThat(SnapshotInnings.firstBattingTeamId(match, List.of(both))).isNull();

        match.setWinner(india);
        match.setResultText("India won by 7 wkts");
        assertThat(SnapshotInnings.firstBattingTeamId(match, List.of(both))).isEqualTo(2L);
        match.setResultText("India won by 7 runs");
        assertThat(SnapshotInnings.firstBattingTeamId(match, List.of(both))).isEqualTo(1L);

        match.setTossWinner(india);
        match.setTossDecision(TossDecision.BOWL);
        assertThat(SnapshotInnings.firstBattingTeamId(match, List.of(both))).isEqualTo(2L);
    }

    @Test
    void readsTheCombinedLabelAndIgnoresUnusableLines() {
        var combined = snap(line("India Inning 1", 165, 3, "18"), line("India,Sri Lanka Inning 1", 164, 7, "20"));
        assertThat(SnapshotInnings.scores(match, combined).get(2L).runs()).isEqualTo(164);
        assertThat(SnapshotInnings.scores(match, snap(line("India Inning 1", 0, 0, "0"), line("Nepal Inning 1", 9, 0, "1")))).isEmpty();
        assertThat(SnapshotInnings.legalBalls("12.5")).isEqualTo(77);
        assertThat(SnapshotInnings.legalBalls("")).isEqualTo(-1);
    }

    private static ScoreSnapshot snap(ScoreSnapshot.Line... lines) {
        return new ScoreSnapshot("CRICKETDATA", "Live", List.of(lines), Instant.EPOCH);
    }

    private static ScoreSnapshot.Line line(String inning, int runs, int wickets, String overs) {
        return new ScoreSnapshot.Line(inning, runs, wickets, overs);
    }

    private static Team team(long id, String name) {
        Team t = mock(Team.class);
        when(t.getId()).thenReturn(id);
        when(t.getName()).thenReturn(name);
        return t;
    }
}
