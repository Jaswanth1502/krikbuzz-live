package com.krikbuzz.prediction;

import com.krikbuzz.scoring.MatchScoreState;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure settlement rules. Points: winner 10; top scorer 25; top wicket-taker 25; first-innings score
 * 30 / 20 / 10 within 5 / 10 / 20 runs. Joint leaders all count. Unknowable outcomes are VOID.
 */
public final class PredictionScoring {

    public static final int WINNER_POINTS = 10;
    public static final int TOP_PLAYER_POINTS = 25;

    private PredictionScoring() {
    }

    /** Facts needed to settle; null fields mean "not known" and void the matching prediction type. */
    public record Outcome(Long winnerTeamId, boolean tie, Set<Long> topScorers, Set<Long> topWicketTakers,
                          Integer firstInningsRuns) {

        public static Outcome fromState(Long winnerTeamId, boolean tie, MatchScoreState s) {
            if (s == null || s.innings.isEmpty()) return new Outcome(winnerTeamId, tie, null, null, null);
            Map<Long, Integer> runs = new HashMap<>();
            Map<Long, Integer> wickets = new HashMap<>();
            for (MatchScoreState.Innings in : s.innings) {
                in.batters.forEach((id, b) -> runs.merge(id, b.runs, Integer::sum));
                in.bowlers.forEach((id, b) -> wickets.merge(id, b.wickets, Integer::sum));
            }
            return new Outcome(winnerTeamId, tie, leaders(runs), leaders(wickets), s.innings.get(0).runs);
        }

        /** Everyone sharing the maximum; null (void) when the maximum is 0. */
        static Set<Long> leaders(Map<Long, Integer> totals) {
            int max = totals.values().stream().max(Comparator.naturalOrder()).orElse(0);
            if (max == 0) return null;
            Set<Long> top = new HashSet<>();
            totals.forEach((id, v) -> {
                if (v == max) top.add(id);
            });
            return top;
        }
    }

    public record Settlement(PredictionStatus status, int points) {
    }

    public static Settlement settle(PredictionType type, String value, Outcome o) {
        return switch (type) {
            case MATCH_WINNER -> {
                if (o.tie() || o.winnerTeamId() == null) yield new Settlement(PredictionStatus.VOID, 0);
                yield hit(o.winnerTeamId().toString().equals(value), WINNER_POINTS);
            }
            case TOP_SCORER -> o.topScorers() == null ? new Settlement(PredictionStatus.VOID, 0)
                    : hit(o.topScorers().contains(Long.valueOf(value)), TOP_PLAYER_POINTS);
            case TOP_WICKET_TAKER -> o.topWicketTakers() == null ? new Settlement(PredictionStatus.VOID, 0)
                    : hit(o.topWicketTakers().contains(Long.valueOf(value)), TOP_PLAYER_POINTS);
            case FIRST_INNINGS_SCORE -> {
                if (o.firstInningsRuns() == null) yield new Settlement(PredictionStatus.VOID, 0);
                int diff = Math.abs(Integer.parseInt(value) - o.firstInningsRuns());
                int points = diff <= 5 ? 30 : diff <= 10 ? 20 : diff <= 20 ? 10 : 0;
                yield new Settlement(points > 0 ? PredictionStatus.WON : PredictionStatus.LOST, points);
            }
        };
    }

    private static Settlement hit(boolean correct, int points) {
        return correct ? new Settlement(PredictionStatus.WON, points) : new Settlement(PredictionStatus.LOST, 0);
    }
}
