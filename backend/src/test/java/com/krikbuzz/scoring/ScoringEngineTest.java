package com.krikbuzz.scoring;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.delivery.ExtrasType;
import com.krikbuzz.delivery.WicketType;
import com.krikbuzz.match.TossDecision;
import com.krikbuzz.scoring.MatchScoreState.Innings;
import com.krikbuzz.scoring.MatchScoreState.Phase;
import com.krikbuzz.scoring.MatchScoreState.ResultType;
import com.krikbuzz.scoring.ScoringEvent.BatterIn;
import com.krikbuzz.scoring.ScoringEvent.Delivery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Edge cases of the cricket rules. Team 1 players are 101–111, team 2 players are 201–211. */
class ScoringEngineTest {

    static final long HOME = 1, AWAY = 2;
    static final List<Long> HOME_XI = LongStream.rangeClosed(101, 111).boxed().toList();
    static final List<Long> AWAY_XI = LongStream.rangeClosed(201, 211).boxed().toList();

    MatchScoreState s;
    List<ScoringEvent> log;

    @BeforeEach
    void startT20() {
        s = new MatchScoreState(20);
        log = new ArrayList<>();
        apply(new ScoringEvent.MatchStarted(HOME, TossDecision.BAT, HOME, HOME_XI, AWAY, AWAY_XI));
        apply(new ScoringEvent.InningsStarted(HOME, 101, 102));
    }

    // ------------------------------------------------------------------ basics

    @Test
    void tossDecidesWhoBatsFirst() {
        MatchScoreState t = new MatchScoreState(20);
        ScoringEngine.apply(t, new ScoringEvent.MatchStarted(HOME, TossDecision.BOWL, HOME, HOME_XI, AWAY, AWAY_XI));
        assertThat(ScoringEngine.firstBattingTeam(t)).isEqualTo(AWAY);
        assertThatThrownBy(() -> ScoringEngine.apply(t, new ScoringEvent.InningsStarted(HOME, 101, 102)))
                .isInstanceOf(ScoringException.class);
    }

    @Test
    void oddRunsRotateStrikeEvenRunsDoNot() {
        ball(1);
        assertThat(in().strikerId).isEqualTo(102);
        ball(2);
        assertThat(in().strikerId).isEqualTo(102);
        ball(4);
        assertThat(in().strikerId).isEqualTo(102);
        assertThat(in().runs).isEqualTo(7);
        assertThat(in().batters.get(102L).fours).isEqualTo(1);
    }

    @Test
    void overEndSwapsStrikeAndCountsMaiden() {
        for (int i = 0; i < 6; i++) ball(0);
        assertThat(in().legalBalls).isEqualTo(6);
        assertThat(in().oversText()).isEqualTo("1.0");
        assertThat(in().strikerId).isEqualTo(102);
        assertThat(in().bowlers.get(201L).maidens).isEqualTo(1);
        assertThat(in().bowlers.get(201L).dots).isEqualTo(6);
    }

    @Test
    void singleOffLastBallKeepsStrikeAfterOverChange() {
        for (int i = 0; i < 5; i++) ball(0);
        ball(1);
        assertThat(in().strikerId).isEqualTo(101); // crossed, then swapped at over end
    }

    // ------------------------------------------------------------------ extras

    @Test
    void wideIsPenaltyNotLegalNotFacedAndChargedToBowler() {
        apply(del(201, ExtrasType.WIDE, 0, 0));
        assertThat(in().runs).isEqualTo(1);
        assertThat(in().legalBalls).isZero();
        assertThat(in().extras.wides).isEqualTo(1);
        assertThat(in().batters.get(101L).balls).isZero();
        assertThat(in().bowlers.get(201L).runsConceded).isEqualTo(1);
        assertThat(in().bowlers.get(201L).wides).isEqualTo(1);
    }

    @Test
    void wideWithRunsTakenRotatesOnRunsRunOnly() {
        apply(del(201, ExtrasType.WIDE, 0, 1)); // 1 penalty + 1 run
        assertThat(in().runs).isEqualTo(2);
        assertThat(in().extras.wides).isEqualTo(2);
        assertThat(in().strikerId).isEqualTo(102);
        apply(del(201, ExtrasType.WIDE, 0, 4)); // wide to the boundary = 5 wides
        assertThat(in().extras.wides).isEqualTo(7);
        assertThat(in().strikerId).isEqualTo(102);
    }

    @Test
    void noBallCreditsBatRunsCountsAsFacedAndGivesFreeHit() {
        apply(new Delivery(201, 101, 102, 4, ExtrasType.NO_BALL, 0, null, null));
        assertThat(in().runs).isEqualTo(5);
        assertThat(in().legalBalls).isZero();
        assertThat(in().batters.get(101L).runs).isEqualTo(4);
        assertThat(in().batters.get(101L).balls).isEqualTo(1);
        assertThat(in().bowlers.get(201L).runsConceded).isEqualTo(5);
        assertThat(in().freeHitNext).isTrue();
    }

    @Test
    void freeHitSurvivesWideAndEndsOnLegalBall() {
        apply(new Delivery(201, 101, 102, 0, ExtrasType.NO_BALL, 0, null, null));
        apply(del(201, ExtrasType.WIDE, 0, 0));
        assertThat(in().freeHitNext).isTrue();
        ball(0);
        assertThat(in().freeHitNext).isFalse();
        assertThat(in().legalBalls).isEqualTo(1);
    }

    @Test
    void freeHitAllowsOnlyRunOut() {
        apply(new Delivery(201, 101, 102, 0, ExtrasType.NO_BALL, 0, null, null));
        assertThatThrownBy(() -> wicket(WicketType.BOWLED, 101)).hasMessageContaining("free hit");
        assertThatThrownBy(() -> apply(new Delivery(201, 101, 102, 0, ExtrasType.WIDE, 0, WicketType.STUMPED, 101L)))
                .isInstanceOf(ScoringException.class);
        wicket(WicketType.RUN_OUT, 101);
        assertThat(in().wickets).isEqualTo(1);
    }

    @Test
    void byesAndLegByesAreNotChargedToBowlerButAreLegal() {
        apply(del(201, ExtrasType.BYE, 0, 2));
        apply(del(201, ExtrasType.LEG_BYE, 0, 1));
        assertThat(in().runs).isEqualTo(3);
        assertThat(in().legalBalls).isEqualTo(2);
        assertThat(in().extras.byes).isEqualTo(2);
        assertThat(in().extras.legByes).isEqualTo(1);
        assertThat(in().bowlers.get(201L).runsConceded).isZero();
        assertThat(in().batters.get(101L).balls).isEqualTo(2);
        assertThat(in().strikerId).isEqualTo(102);
    }

    @Test
    void maidenAllowsByesButNotWides() {
        for (int i = 0; i < 5; i++) ball(0);
        apply(del(201, ExtrasType.LEG_BYE, 0, 1));
        assertThat(in().bowlers.get(201L).maidens).isEqualTo(1);
    }

    @Test
    void rejectsInvalidExtrasCombinations() {
        assertThatThrownBy(() -> apply(new Delivery(201, 101, 102, 2, ExtrasType.WIDE, 0, null, null)))
                .isInstanceOf(ScoringException.class);
        assertThatThrownBy(() -> apply(new Delivery(201, 101, 102, 0, ExtrasType.BYE, 0, null, null)))
                .isInstanceOf(ScoringException.class);
        assertThatThrownBy(() -> apply(new Delivery(201, 101, 102, 7, null, 0, null, null)))
                .isInstanceOf(ScoringException.class);
        assertThatThrownBy(() -> apply(new Delivery(201, 101, 102, 0, null, 1, null, null)))
                .isInstanceOf(ScoringException.class);
    }

    // ------------------------------------------------------------------ bowlers

    @Test
    void bowlerCannotBowlConsecutiveOversOrChangeMidOver() {
        ball(0);
        assertThatThrownBy(() -> apply(new Delivery(202, 101, 102, 0, null, 0, null, null)))
                .hasMessageContaining("completed by bowler");
        for (int i = 0; i < 5; i++) ball(0);
        assertThatThrownBy(() -> apply(new Delivery(201, 102, 101, 0, null, 0, null, null)))
                .hasMessageContaining("consecutive");
    }

    @Test
    void bowlerLimitedToFourOversInT20() {
        long[] bowlers = {201, 202};
        for (int over = 0; over < 8; over++) {
            long b = bowlers[over % 2];
            for (int i = 0; i < 6; i++) apply(new Delivery(b, in().strikerId, in().nonStrikerId, 0, null, 0, null, null));
        }
        // over 9: 201 has bowled 4 already
        assertThatThrownBy(() -> apply(new Delivery(201, in().strikerId, in().nonStrikerId, 0, null, 0, null, null)))
                .hasMessageContaining("all 4 overs");
        assertThat(ScoringEngine.maxOversPerBowler(new MatchScoreState(50))).isEqualTo(10);
        assertThat(ScoringEngine.maxOversPerBowler(new MatchScoreState(5))).isEqualTo(1);
        assertThat(ScoringEngine.maxOversPerBowler(new MatchScoreState(7))).isEqualTo(2);
    }

    // ------------------------------------------------------------------ wickets

    @Test
    void wicketCreditsBowlerAndWaitsForNextBatter() {
        wicket(WicketType.BOWLED, 101);
        assertThat(s.phase).isEqualTo(Phase.AWAITING_BATTER);
        assertThat(in().bowlers.get(201L).wickets).isEqualTo(1);
        assertThat(in().batters.get(101L).dismissedBy).isEqualTo(201);
        assertThat(in().fallOfWickets).singleElement().satisfies(f -> {
            assertThat(f.runs()).isZero();
            assertThat(f.overs()).isEqualTo("0.1");
        });
        assertThatThrownBy(() -> apply(new Delivery(201, 103, 102, 0, null, 0, null, null))).hasMessageContaining("phase");
        apply(new BatterIn(103));
        assertThat(in().strikerId).isEqualTo(103);
    }

    @Test
    void runOutIsNotCreditedToBowlerAndCanDismissNonStriker() {
        apply(new Delivery(201, 101, 102, 1, null, 0, WicketType.RUN_OUT, 102L));
        // they crossed for 1 (101 now at non-striker end... strike swapped), 102 run out
        assertThat(in().runs).isEqualTo(1);
        assertThat(in().bowlers.get(201L).wickets).isZero();
        assertThat(in().batters.get(102L).out).isTrue();
        assertThat(in().nonStrikerId).isEqualTo(101);
        assertThat(in().strikerId).isNull();
        apply(new BatterIn(103));
        assertThat(in().strikerId).isEqualTo(103);
    }

    @Test
    void bowledCannotDismissNonStrikerOrHaveRuns() {
        assertThatThrownBy(() -> wicket(WicketType.BOWLED, 102)).hasMessageContaining("striker");
        assertThatThrownBy(() -> apply(new Delivery(201, 101, 102, 2, null, 0, WicketType.CAUGHT, 101L)))
                .hasMessageContaining("runs");
    }

    @Test
    void stumpedOffWideIsAllowedButCaughtIsNot() {
        assertThatThrownBy(() -> apply(new Delivery(201, 101, 102, 0, ExtrasType.WIDE, 0, WicketType.CAUGHT, 101L)))
                .hasMessageContaining("wide");
        apply(new Delivery(201, 101, 102, 0, ExtrasType.WIDE, 0, WicketType.STUMPED, 101L));
        assertThat(in().wickets).isEqualTo(1);
        assertThat(in().runs).isEqualTo(1);
        assertThat(in().legalBalls).isZero();
    }

    @Test
    void wicketOnLastBallOfOverLeavesNonStrikerOnStrike() {
        for (int i = 0; i < 5; i++) ball(0);
        wicket(WicketType.LBW, 101);
        assertThat(in().strikerId).isEqualTo(102);
        assertThat(in().nonStrikerId).isNull();
        apply(new BatterIn(103));
        assertThat(in().nonStrikerId).isEqualTo(103);
    }

    @Test
    void batterCannotBatTwiceOrComeFromOtherTeam() {
        wicket(WicketType.BOWLED, 101);
        assertThatThrownBy(() -> apply(new BatterIn(101))).hasMessageContaining("already batted");
        assertThatThrownBy(() -> apply(new BatterIn(205))).hasMessageContaining("batting XI");
    }

    @Test
    void allOutEndsInningsAtTenWickets() {
        long next = 103;
        for (int w = 0; w < 10; w++) {
            long bowler = (in().legalBalls / 6) % 2 == 0 ? 201 : 202;
            apply(new Delivery(bowler, in().strikerId, in().nonStrikerId, 0, null, 0, WicketType.BOWLED, in().strikerId));
            if (w < 9) apply(new BatterIn(next++));
        }
        assertThat(in().wickets).isEqualTo(10);
        assertThat(in().completed).isTrue();
        assertThat(s.phase).isEqualTo(Phase.AWAITING_INNINGS);
    }

    // ------------------------------------------------------------------ innings & results

    @Test
    void secondInningsTargetAndChaseWinByWickets() {
        MatchScoreState t = shortMatch(1);
        playOver(t, 201, new int[]{4, 4, 0, 1, 0, 0}); // 9
        assertThat(t.phase).isEqualTo(Phase.AWAITING_INNINGS);
        ScoringEngine.apply(t, new ScoringEvent.InningsStarted(AWAY, 201, 202));
        assertThat(t.current().target).isEqualTo(10);
        playOver(t, 101, new int[]{6, 4}); // 10 off 2 balls -> chase complete immediately
        assertThat(t.phase).isEqualTo(Phase.COMPLETED);
        assertThat(t.current().legalBalls).isEqualTo(2);
        assertThat(t.result.type()).isEqualTo(ResultType.WIN_BY_WICKETS);
        assertThat(t.result.winnerTeamId()).isEqualTo(AWAY);
        assertThat(t.result.margin()).isEqualTo(10);
        assertThat(t.result.text()).isEqualTo("won by 10 wickets");
    }

    @Test
    void defendingTeamWinsByRuns() {
        MatchScoreState t = shortMatch(1);
        playOver(t, 201, new int[]{6, 6, 0, 0, 0, 0});
        ScoringEngine.apply(t, new ScoringEvent.InningsStarted(AWAY, 201, 202));
        playOver(t, 101, new int[]{1, 1, 1, 0, 0, 0});
        assertThat(t.result.type()).isEqualTo(ResultType.WIN_BY_RUNS);
        assertThat(t.result.winnerTeamId()).isEqualTo(HOME);
        assertThat(t.result.margin()).isEqualTo(9);
    }

    @Test
    void scoresLevelIsTie() {
        MatchScoreState t = shortMatch(1);
        playOver(t, 201, new int[]{2, 2, 0, 0, 0, 0});
        ScoringEngine.apply(t, new ScoringEvent.InningsStarted(AWAY, 201, 202));
        playOver(t, 101, new int[]{4, 0, 0, 0, 0, 0});
        assertThat(t.result.type()).isEqualTo(ResultType.TIE);
        assertThat(t.result.winnerTeamId()).isNull();
    }

    @Test
    void chaseCanBeWonWithAWideOrNoBall() {
        MatchScoreState t = shortMatch(1);
        playOver(t, 201, new int[]{0, 0, 0, 0, 0, 0});
        ScoringEngine.apply(t, new ScoringEvent.InningsStarted(AWAY, 201, 202));
        ScoringEngine.apply(t, new Delivery(101, 201, 202, 0, ExtrasType.WIDE, 0, null, null));
        assertThat(t.phase).isEqualTo(Phase.COMPLETED);
        assertThat(t.result.winnerTeamId()).isEqualTo(AWAY);
    }

    @Test
    void nothingCanHappenAfterCompletion() {
        MatchScoreState t = shortMatch(1);
        playOver(t, 201, new int[]{0, 0, 0, 0, 0, 0});
        ScoringEngine.apply(t, new ScoringEvent.InningsStarted(AWAY, 201, 202));
        playOver(t, 101, new int[]{1});
        assertThatThrownBy(() -> ScoringEngine.apply(t, new Delivery(101, 202, 201, 0, null, 0, null, null)))
                .hasMessageContaining("COMPLETED");
    }

    @Test
    void replayIsDeterministicAndStateRoundTripsThroughJson() throws Exception {
        ball(1);
        ball(4);
        apply(del(201, ExtrasType.WIDE, 0, 0));
        wicket(WicketType.CAUGHT, in().strikerId);
        apply(new BatterIn(103));
        MatchScoreState replayed = ScoringEngine.replay(20, log);
        ObjectMapper om = new ObjectMapper();
        assertThat(om.writeValueAsString(replayed)).isEqualTo(om.writeValueAsString(s));

        MatchScoreState back = om.readValue(om.writeValueAsString(s), MatchScoreState.class);
        assertThat(om.writeValueAsString(back)).isEqualTo(om.writeValueAsString(s));
        // events themselves survive JSON (MatchEvent payloads)
        String json = om.writeValueAsString(log.get(2));
        assertThat(om.readValue(json, ScoringEvent.class)).isEqualTo(log.get(2));
    }

    @Test
    void largePlayerIdsAreComparedByValue() {
        // Regression: ids outside the Long cache (-128..127) were compared by reference.
        List<Long> h = LongStream.rangeClosed(100_001, 100_011).boxed().toList();
        List<Long> a = LongStream.rangeClosed(200_001, 200_011).boxed().toList();
        MatchScoreState t = new MatchScoreState(20);
        ScoringEngine.apply(t, new ScoringEvent.MatchStarted(5000, TossDecision.BAT, 5000, h, 6000, a));
        ScoringEngine.apply(t, new ScoringEvent.InningsStarted(5000, 100_001, 100_002));
        ScoringEngine.apply(t, new Delivery(200_011, 100_001, 100_002, 0, null, 0, WicketType.BOWLED,
                Long.valueOf(100_001)));
        assertThat(t.current().wickets).isEqualTo(1);
        ScoringEngine.apply(t, new BatterIn(100_003));
        ScoringEngine.apply(t, new Delivery(200_011, 100_003, 100_002, 1, null, 0, WicketType.RUN_OUT,
                Long.valueOf(100_002)));
        assertThat(t.current().batters.get(100_002L).out).isTrue();
    }

    // ------------------------------------------------------------------ helpers

    private Innings in() {
        return s.current();
    }

    private void apply(ScoringEvent e) {
        ScoringEngine.apply(s, e);
        log.add(e);
    }

    /** Fair delivery by bowler 201 (or 202 on even-numbered overs). */
    private void ball(int runs) {
        long bowler = in().currentBowlerId != null ? in().currentBowlerId : ((in().legalBalls / 6) % 2 == 0 ? 201 : 202);
        apply(new Delivery(bowler, in().strikerId, in().nonStrikerId, runs, null, 0, null, null));
    }

    private Delivery del(long bowler, ExtrasType x, int bat, int extra) {
        return new Delivery(bowler, in().strikerId, in().nonStrikerId, bat, x, extra, null, null);
    }

    private void wicket(WicketType w, long out) {
        apply(new Delivery(201, in().strikerId, in().nonStrikerId, 0, null, 0, w, out));
    }

    private static MatchScoreState shortMatch(int overs) {
        MatchScoreState t = new MatchScoreState(overs);
        ScoringEngine.apply(t, new ScoringEvent.MatchStarted(HOME, TossDecision.BAT, HOME, HOME_XI, AWAY, AWAY_XI));
        ScoringEngine.apply(t, new ScoringEvent.InningsStarted(HOME, 101, 102));
        return t;
    }

    private static void playOver(MatchScoreState t, long bowler, int[] runs) {
        for (int r : runs) {
            Innings i = t.current();
            ScoringEngine.apply(t, new Delivery(bowler, i.strikerId, i.nonStrikerId, r, null, 0, null, null));
        }
    }
}
