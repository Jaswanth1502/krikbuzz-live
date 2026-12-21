package com.krikbuzz.prediction;

import com.krikbuzz.prediction.PredictionScoring.Outcome;
import com.krikbuzz.prediction.PredictionScoring.Settlement;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PredictionScoringTest {

    final Outcome outcome = new Outcome(7L, false, Set.of(101L, 102L), Set.of(205L), 160);

    @Test
    void winner() {
        assertThat(PredictionScoring.settle(PredictionType.MATCH_WINNER, "7", outcome))
                .isEqualTo(new Settlement(PredictionStatus.WON, 10));
        assertThat(PredictionScoring.settle(PredictionType.MATCH_WINNER, "8", outcome))
                .isEqualTo(new Settlement(PredictionStatus.LOST, 0));
    }

    @Test
    void tieOrUnknownWinnerVoids() {
        Outcome tie = new Outcome(null, true, null, null, null);
        assertThat(PredictionScoring.settle(PredictionType.MATCH_WINNER, "7", tie).status()).isEqualTo(PredictionStatus.VOID);
        Outcome unknown = new Outcome(null, false, null, null, null);
        assertThat(PredictionScoring.settle(PredictionType.TOP_SCORER, "101", unknown).status()).isEqualTo(PredictionStatus.VOID);
    }

    @Test
    void jointTopScorersBothWin() {
        assertThat(PredictionScoring.settle(PredictionType.TOP_SCORER, "101", outcome).points()).isEqualTo(25);
        assertThat(PredictionScoring.settle(PredictionType.TOP_SCORER, "102", outcome).points()).isEqualTo(25);
        assertThat(PredictionScoring.settle(PredictionType.TOP_SCORER, "103", outcome).status()).isEqualTo(PredictionStatus.LOST);
        assertThat(PredictionScoring.settle(PredictionType.TOP_WICKET_TAKER, "205", outcome).points()).isEqualTo(25);
    }

    @Test
    void firstInningsScoreBands() {
        assertThat(PredictionScoring.settle(PredictionType.FIRST_INNINGS_SCORE, "165", outcome).points()).isEqualTo(30);
        assertThat(PredictionScoring.settle(PredictionType.FIRST_INNINGS_SCORE, "150", outcome).points()).isEqualTo(20);
        assertThat(PredictionScoring.settle(PredictionType.FIRST_INNINGS_SCORE, "180", outcome).points()).isEqualTo(10);
        Settlement miss = PredictionScoring.settle(PredictionType.FIRST_INNINGS_SCORE, "181", outcome);
        assertThat(miss).isEqualTo(new Settlement(PredictionStatus.LOST, 0));
    }

    @Test
    void leadersVoidWhenNobodyScored() {
        assertThat(Outcome.leaders(Map.of(1L, 0, 2L, 0))).isNull();
        assertThat(Outcome.leaders(Map.of(1L, 3, 2L, 3, 4L, 1))).containsExactlyInAnyOrder(1L, 2L);
    }
}
