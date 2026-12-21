package com.krikbuzz.simulator;

import com.krikbuzz.delivery.ExtrasType;
import com.krikbuzz.delivery.WicketType;
import com.krikbuzz.match.TossDecision;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.MatchScoreState.Innings;
import com.krikbuzz.scoring.ScoringEngine;
import com.krikbuzz.scoring.ScoringEvent;

import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Proposes the next event of a simulated match. It reads the state but never computes scores: the
 * {@link ScoringEngine} validates and applies whatever is proposed. Randomness is derived from
 * (seed, sequence), so a match replays identically and survives restarts.
 */
public final class DeliveryGenerator {

    /** Outcome weights per 1000 balls for a top-order batter (positions 1–7). */
    private static final int[] TOP = {30, 8, 45, 15, 330, 345, 80, 7, 105, 35};
    /** Lower-order batters (8–11): more wickets, fewer runs. */
    private static final int[] TAIL = {30, 8, 95, 15, 380, 300, 60, 5, 82, 25};
    private static final Outcome[] OUTCOMES = Outcome.values();

    enum Outcome { WIDE, NO_BALL, WICKET, BYES, DOT, ONE, TWO, THREE, FOUR, SIX }

    private DeliveryGenerator() {
    }

    public static ScoringEvent next(MatchScoreState s, long homeTeamId, List<Long> homeXi, long awayTeamId,
                                    List<Long> awayXi, long seed, long sequence) {
        Random rnd = new Random(seed * 1_000_003L + sequence);
        return switch (s.phase) {
            case NOT_STARTED -> new ScoringEvent.MatchStarted(rnd.nextBoolean() ? homeTeamId : awayTeamId,
                    rnd.nextInt(100) < 60 ? TossDecision.BOWL : TossDecision.BAT, homeTeamId, homeXi, awayTeamId, awayXi);
            case AWAITING_INNINGS -> {
                long batting = s.innings.isEmpty() ? ScoringEngine.firstBattingTeam(s) : s.innings.get(0).bowlingTeamId;
                List<Long> order = s.squads.get(batting);
                yield new ScoringEvent.InningsStarted(batting, order.get(0), order.get(1));
            }
            case AWAITING_BATTER -> {
                Innings in = s.current();
                long next = s.squads.get(in.battingTeamId).stream()
                        .filter(p -> !in.batters.containsKey(p)).findFirst()
                        .orElseThrow(() -> new IllegalStateException("No batter left"));
                yield new ScoringEvent.BatterIn(next);
            }
            case IN_PLAY -> delivery(s, rnd);
            case COMPLETED -> throw new IllegalStateException("Match is complete");
        };
    }

    private static ScoringEvent delivery(MatchScoreState s, Random rnd) {
        Innings in = s.current();
        long bowler = in.currentBowlerId != null ? in.currentBowlerId : chooseBowler(s, in, rnd);
        int position = in.battingOrder.indexOf(in.strikerId) + 1;
        Outcome o = pick(position <= 7 ? TOP : TAIL, rnd);
        long st = in.strikerId, ns = in.nonStrikerId;
        boolean freeHit = in.freeHitNext;
        return switch (o) {
            case WIDE -> new ScoringEvent.Delivery(bowler, st, ns, 0, ExtrasType.WIDE, rnd.nextInt(20) == 0 ? 4 : 0, null, null);
            case NO_BALL -> new ScoringEvent.Delivery(bowler, st, ns, rnd.nextInt(3) == 0 ? 1 : 0, ExtrasType.NO_BALL, 0, null, null);
            case BYES -> new ScoringEvent.Delivery(bowler, st, ns, 0, rnd.nextBoolean() ? ExtrasType.LEG_BYE : ExtrasType.BYE,
                    rnd.nextInt(4) == 0 ? 4 : 1, null, null);
            case WICKET -> wicket(bowler, st, ns, freeHit, rnd);
            case DOT -> fair(bowler, st, ns, 0);
            case ONE -> fair(bowler, st, ns, 1);
            case TWO -> fair(bowler, st, ns, 2);
            case THREE -> fair(bowler, st, ns, 3);
            case FOUR -> fair(bowler, st, ns, 4);
            case SIX -> fair(bowler, st, ns, 6);
        };
    }

    private static ScoringEvent wicket(long bowler, long st, long ns, boolean freeHit, Random rnd) {
        int r = rnd.nextInt(100);
        if (freeHit || r >= 93) { // run out: either end, possibly after completing a run
            boolean strikerOut = rnd.nextBoolean();
            int runs = rnd.nextInt(3) == 0 ? 1 : 0;
            return new ScoringEvent.Delivery(bowler, st, ns, runs, null, 0, WicketType.RUN_OUT, strikerOut ? st : ns);
        }
        WicketType w = r < 55 ? WicketType.CAUGHT : r < 75 ? WicketType.BOWLED : r < 90 ? WicketType.LBW : WicketType.STUMPED;
        return new ScoringEvent.Delivery(bowler, st, ns, 0, null, 0, w, st);
    }

    private static ScoringEvent fair(long bowler, long st, long ns, int runs) {
        return new ScoringEvent.Delivery(bowler, st, ns, runs, null, 0, null, null);
    }

    /** The last six of the fielding XI bowl; whoever has bowled least and is eligible goes next. */
    static long chooseBowler(MatchScoreState s, Innings in, Random rnd) {
        List<Long> xi = s.squads.get(in.bowlingTeamId);
        Integer max = ScoringEngine.maxOversPerBowler(s);
        Comparator<Long> byOvers = Comparator.comparingInt(p -> overs(in, p));
        List<Long> candidates = xi.subList(5, xi.size()).stream()
                .filter(p -> !p.equals(in.lastOverBowlerId))
                .filter(p -> max == null || overs(in, p) < max)
                .sorted(byOvers.thenComparingInt(p -> rnd.nextInt(1000)))
                .toList();
        if (!candidates.isEmpty()) return candidates.get(0);
        return xi.stream().filter(p -> !p.equals(in.lastOverBowlerId))
                .filter(p -> max == null || overs(in, p) < max)
                .min(byOvers).orElseThrow(() -> new IllegalStateException("No eligible bowler"));
    }

    private static int overs(Innings in, long bowler) {
        MatchScoreState.BowlerStats b = in.bowlers.get(bowler);
        return b == null ? 0 : b.legalBalls / 6;
    }

    private static Outcome pick(int[] weights, Random rnd) {
        int total = 0;
        for (int w : weights) total += w;
        int x = rnd.nextInt(total);
        for (int i = 0; i < weights.length; i++) {
            x -= weights[i];
            if (x < 0) return OUTCOMES[i];
        }
        return Outcome.DOT;
    }
}
