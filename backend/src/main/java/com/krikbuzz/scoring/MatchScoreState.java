package com.krikbuzz.scoring;

import com.krikbuzz.delivery.WicketType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Full computed score of a match. A plain data carrier (public fields) so it serializes cleanly to the
 * {@code match_states.state} JSONB column; only {@link ScoringEngine} mutates it.
 */
public class MatchScoreState {

    public enum Phase { NOT_STARTED, AWAITING_INNINGS, IN_PLAY, AWAITING_BATTER, COMPLETED }

    public enum ResultType { WIN_BY_RUNS, WIN_BY_WICKETS, TIE }

    public Integer oversPerInnings;
    public int maxInnings = 2;
    public boolean freeHitsEnabled = true;
    public Phase phase = Phase.NOT_STARTED;

    public Long homeTeamId;
    public Long awayTeamId;
    public Map<Long, List<Long>> squads = new LinkedHashMap<>();
    public Long tossWinnerTeamId;
    public String tossDecision;

    public List<Innings> innings = new ArrayList<>();
    public Result result;
    /** Only for provider (real) matches that report score lines instead of deliveries. */
    public ScoreSnapshot snapshot;
    /** Last time a successful provider response included this match (even if score was unchanged). */
    public Instant lastCheckedAt;

    public MatchScoreState() {
    }

    public MatchScoreState(Integer oversPerInnings) {
        this.oversPerInnings = oversPerInnings;
    }

    public Innings current() {
        return innings.isEmpty() ? null : innings.get(innings.size() - 1);
    }

    public static class Innings {
        public int number;
        public long battingTeamId;
        public long bowlingTeamId;
        public int runs;
        public int wickets;
        public int legalBalls;
        public Extras extras = new Extras();
        public Integer target;
        public boolean completed;
        public Long strikerId;
        public Long nonStrikerId;
        public Long currentBowlerId;
        public Long lastOverBowlerId;
        public int currentOverRuns;
        public boolean currentOverConcededByBowler;
        public boolean freeHitNext;
        /** Order of appearance. JSONB does not keep object key order, so the maps below are unordered. */
        public List<Long> battingOrder = new ArrayList<>();
        public List<Long> bowlingOrder = new ArrayList<>();
        public Map<Long, BatterStats> batters = new LinkedHashMap<>();
        public Map<Long, BowlerStats> bowlers = new LinkedHashMap<>();
        public List<FallOfWicket> fallOfWickets = new ArrayList<>();
        public List<String> currentOver = new ArrayList<>();

        public String oversText() {
            return (legalBalls / 6) + "." + (legalBalls % 6);
        }
    }

    public static class Extras {
        public int wides;
        public int noBalls;
        public int byes;
        public int legByes;
        public int penalty;

        public int total() {
            return wides + noBalls + byes + legByes + penalty;
        }
    }

    public static class BatterStats {
        public int runs;
        public int balls;
        public int fours;
        public int sixes;
        public boolean out;
        public WicketType dismissal;
        public Long dismissedBy;
    }

    public static class BowlerStats {
        public int legalBalls;
        public int runsConceded;
        public int wickets;
        public int wides;
        public int noBalls;
        public int maidens;
        public int dots;
    }

    public record FallOfWicket(int wicket, int runs, String overs, long batterId) {
    }

    public record Result(ResultType type, Long winnerTeamId, int margin, String text) {
    }
}
