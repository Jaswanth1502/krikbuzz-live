package com.krikbuzz.scoring;

import com.krikbuzz.delivery.ExtrasType;
import com.krikbuzz.delivery.WicketType;
import com.krikbuzz.match.TossDecision;
import com.krikbuzz.scoring.MatchScoreState.BatterStats;
import com.krikbuzz.scoring.MatchScoreState.BowlerStats;
import com.krikbuzz.scoring.MatchScoreState.FallOfWicket;
import com.krikbuzz.scoring.MatchScoreState.Innings;
import com.krikbuzz.scoring.MatchScoreState.Phase;
import com.krikbuzz.scoring.MatchScoreState.Result;
import com.krikbuzz.scoring.MatchScoreState.ResultType;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Pure cricket scoring rules for limited-overs matches (no Spring, no I/O). Validates each event against the
 * current state, then mutates the state. Replaying the same events always yields the same state.
 *
 * <p>Implemented rules: wides and no-balls (1-run penalty, not legal, re-bowled), free hit after a no-ball,
 * byes/leg byes (not charged to bowler), strike rotation on odd runs and at over end, bowler may not bowl
 * consecutive overs, per-bowler over limit (one fifth of the innings), dismissal types allowed per delivery type,
 * all out at 10 wickets, innings end on overs/all out/target, target = first innings + 1, result by runs,
 * wickets or tie.
 */
public final class ScoringEngine {

    public static final int WICKETS_FOR_ALL_OUT = 10;

    private static final Set<WicketType> BOWLER_CREDITED =
            EnumSet.of(WicketType.BOWLED, WicketType.CAUGHT, WicketType.LBW, WicketType.STUMPED, WicketType.HIT_WICKET);
    private static final Set<WicketType> ON_NO_BALL_OR_FREE_HIT =
            EnumSet.of(WicketType.RUN_OUT, WicketType.OBSTRUCTING_FIELD, WicketType.HANDLED_BALL);
    private static final Set<WicketType> ON_WIDE =
            EnumSet.of(WicketType.RUN_OUT, WicketType.STUMPED, WicketType.HIT_WICKET, WicketType.OBSTRUCTING_FIELD);
    /** Dismissals where the non-striker may be the one out. */
    private static final Set<WicketType> EITHER_BATTER =
            EnumSet.of(WicketType.RUN_OUT, WicketType.OBSTRUCTING_FIELD, WicketType.RETIRED_OUT, WicketType.TIMED_OUT);

    private ScoringEngine() {
    }

    /** Builds a state from scratch by applying events in order. */
    public static MatchScoreState replay(Integer oversPerInnings, List<ScoringEvent> events) {
        MatchScoreState s = new MatchScoreState(oversPerInnings);
        events.forEach(e -> apply(s, e));
        return s;
    }

    public static MatchScoreState apply(MatchScoreState s, ScoringEvent event) {
        switch (event) {
            case ScoringEvent.MatchStarted e -> matchStarted(s, e);
            case ScoringEvent.InningsStarted e -> inningsStarted(s, e);
            case ScoringEvent.Delivery e -> delivery(s, e);
            case ScoringEvent.BatterIn e -> batterIn(s, e);
        }
        return s;
    }

    // ------------------------------------------------------------------ match / innings lifecycle

    private static void matchStarted(MatchScoreState s, ScoringEvent.MatchStarted e) {
        require(s.phase == Phase.NOT_STARTED, "Match already started");
        require(e.homeTeamId() != e.awayTeamId(), "Teams must differ");
        require(e.tossWinnerTeamId() == e.homeTeamId() || e.tossWinnerTeamId() == e.awayTeamId(),
                "Toss winner must be one of the teams");
        validateXi(e.homeXi());
        validateXi(e.awayXi());
        require(e.homeXi().stream().noneMatch(e.awayXi()::contains), "A player cannot play for both teams");
        s.homeTeamId = e.homeTeamId();
        s.awayTeamId = e.awayTeamId();
        s.squads.put(e.homeTeamId(), List.copyOf(e.homeXi()));
        s.squads.put(e.awayTeamId(), List.copyOf(e.awayXi()));
        s.tossWinnerTeamId = e.tossWinnerTeamId();
        s.tossDecision = e.tossDecision().name();
        s.phase = Phase.AWAITING_INNINGS;
    }

    private static void validateXi(List<Long> xi) {
        require(xi != null && xi.size() == WICKETS_FOR_ALL_OUT + 1, "A playing XI needs exactly 11 players");
        require(xi.stream().distinct().count() == xi.size(), "Duplicate player in playing XI");
    }

    /** The team batting first per the toss. */
    public static long firstBattingTeam(MatchScoreState s) {
        boolean winnerBats = TossDecision.valueOf(s.tossDecision) == TossDecision.BAT;
        long other = s.tossWinnerTeamId.equals(s.homeTeamId) ? s.awayTeamId : s.homeTeamId;
        return winnerBats ? s.tossWinnerTeamId : other;
    }

    private static void inningsStarted(MatchScoreState s, ScoringEvent.InningsStarted e) {
        require(s.phase == Phase.AWAITING_INNINGS, "Cannot start an innings now (phase " + s.phase + ")");
        int number = s.innings.size() + 1;
        long expectedBatting = number == 1 ? firstBattingTeam(s) : s.innings.get(0).bowlingTeamId;
        require(e.battingTeamId() == expectedBatting, "Team " + expectedBatting + " must bat in innings " + number);
        require(e.strikerId() != e.nonStrikerId(), "Openers must be different players");
        List<Long> xi = s.squads.get(e.battingTeamId());
        require(xi.contains(e.strikerId()) && xi.contains(e.nonStrikerId()), "Openers must be in the batting XI");

        Innings in = new Innings();
        in.number = number;
        in.battingTeamId = e.battingTeamId();
        in.bowlingTeamId = e.battingTeamId() == s.homeTeamId ? s.awayTeamId : s.homeTeamId;
        if (number == 2) in.target = s.innings.get(0).runs + 1;
        in.strikerId = e.strikerId();
        in.nonStrikerId = e.nonStrikerId();
        addBatter(in, e.strikerId());
        addBatter(in, e.nonStrikerId());
        s.innings.add(in);
        s.phase = Phase.IN_PLAY;
    }

    private static void batterIn(MatchScoreState s, ScoringEvent.BatterIn e) {
        require(s.phase == Phase.AWAITING_BATTER, "No batter is needed now");
        Innings in = s.current();
        require(s.squads.get(in.battingTeamId).contains(e.batterId()), "Batter is not in the batting XI");
        require(!in.batters.containsKey(e.batterId()), "Batter has already batted this innings");
        if (in.strikerId == null) in.strikerId = e.batterId();
        else in.nonStrikerId = e.batterId();
        addBatter(in, e.batterId());
        s.phase = Phase.IN_PLAY;
    }

    private static void addBatter(Innings in, long id) {
        in.battingOrder.add(id);
        in.batters.put(id, new BatterStats());
    }

    // ------------------------------------------------------------------ deliveries

    private static void delivery(MatchScoreState s, ScoringEvent.Delivery d) {
        require(s.phase == Phase.IN_PLAY, "Cannot bowl now (phase " + s.phase + ")");
        Innings in = s.current();
        validateDelivery(s, in, d);

        ExtrasType x = d.extrasType();
        boolean wide = x == ExtrasType.WIDE;
        boolean noBall = x == ExtrasType.NO_BALL;
        boolean legal = !wide && !noBall;
        boolean freeHit = in.freeHitNext;

        // --- over bookkeeping (new over begins with the first ball after 6 legal balls)
        if (in.legalBalls % 6 == 0 && in.currentOver.isEmpty()) {
            in.currentBowlerId = d.bowlerId();
            in.currentOverRuns = 0;
            in.currentOverConcededByBowler = false;
        }

        // --- runs
        int penalty = (wide || noBall) ? 1 : 0;
        int total = d.batRuns() + d.extraRuns() + penalty;
        in.runs += total;
        switch (x == null ? ExtrasType.PENALTY : x) {
            case WIDE -> in.extras.wides += 1 + d.extraRuns();
            case NO_BALL -> { in.extras.noBalls += 1; in.extras.byes += d.extraRuns(); }
            case BYE -> in.extras.byes += d.extraRuns();
            case LEG_BYE -> in.extras.legByes += d.extraRuns();
            case PENALTY -> { }
        }

        // --- batter
        BatterStats striker = in.batters.get(d.strikerId());
        striker.runs += d.batRuns();
        if (!wide) striker.balls++;
        if (d.batRuns() == 4) striker.fours++;
        if (d.batRuns() == 6) striker.sixes++;

        // --- bowler (byes and leg byes are not charged; wides and no-balls are)
        BowlerStats bowler = in.bowlers.computeIfAbsent(d.bowlerId(), k -> {
            in.bowlingOrder.add(k);
            return new BowlerStats();
        });
        int charged = d.batRuns() + (wide ? 1 + d.extraRuns() : 0) + (noBall ? 1 : 0);
        bowler.runsConceded += charged;
        in.currentOverRuns += total;
        if (charged > 0) in.currentOverConcededByBowler = true;
        if (wide) bowler.wides++;
        if (noBall) bowler.noBalls++;
        if (legal) {
            bowler.legalBalls++;
            in.legalBalls++;
            if (total == 0 && d.wicketType() == null) bowler.dots++;
        }

        // --- free hit: set by a no-ball; survives a following wide/no-ball; consumed by a legal ball
        if (noBall) in.freeHitNext = s.freeHitsEnabled;
        else if (legal) in.freeHitNext = false;

        in.currentOver.add(ballLabel(d, total, freeHit));

        // --- strike rotation on runs physically run (boundaries of 4/6 are even)
        int ran = d.batRuns() + d.extraRuns();
        if (ran % 2 == 1) swapStrike(in);

        // --- wicket
        if (d.wicketType() != null) {
            long outId = d.dismissedId();
            BatterStats out = in.batters.get(outId);
            out.out = true;
            out.dismissal = d.wicketType();
            if (BOWLER_CREDITED.contains(d.wicketType())) {
                bowler.wickets++;
                out.dismissedBy = d.bowlerId();
            }
            in.wickets++;
            in.fallOfWickets.add(new FallOfWicket(in.wickets, in.runs, in.oversText(), outId));
            // new batter takes the dismissed player's end (after any crossing above)
            if (outId == in.strikerId) in.strikerId = null;
            else in.nonStrikerId = null;
        }

        // --- end of over
        boolean overComplete = legal && in.legalBalls % 6 == 0;
        if (overComplete) {
            if (!in.currentOverConcededByBowler) bowler.maidens++;
            in.lastOverBowlerId = d.bowlerId();
            in.currentBowlerId = null;
            in.currentOver.clear();
            swapStrike(in);
        }

        // --- innings / match end
        if (inningsOver(s, in)) {
            completeInnings(s, in);
        } else if (d.wicketType() != null) {
            s.phase = Phase.AWAITING_BATTER;
        }
    }

    private static void validateDelivery(MatchScoreState s, Innings in, ScoringEvent.Delivery d) {
        require(in.strikerId != null && in.nonStrikerId != null, "A batter position is vacant");
        require(d.strikerId() == in.strikerId, "Striker should be " + in.strikerId);
        require(d.nonStrikerId() == in.nonStrikerId, "Non-striker should be " + in.nonStrikerId);
        require(s.squads.get(in.bowlingTeamId).contains(d.bowlerId()), "Bowler is not in the fielding XI");
        require(d.batRuns() >= 0 && d.batRuns() <= 6, "Bat runs must be 0–6");
        require(d.extraRuns() >= 0 && d.extraRuns() <= 6, "Extra runs must be 0–6");

        ExtrasType x = d.extrasType();
        require(x != ExtrasType.PENALTY, "Penalty runs are not supported as a delivery");
        if (x == ExtrasType.WIDE || x == ExtrasType.BYE || x == ExtrasType.LEG_BYE) {
            require(d.batRuns() == 0, x + " cannot have runs off the bat");
        }
        if (x == ExtrasType.BYE || x == ExtrasType.LEG_BYE) require(d.extraRuns() > 0, x + " needs at least 1 run");
        if (x == null) require(d.extraRuns() == 0, "Extra runs need an extras type");

        boolean newOver = in.legalBalls % 6 == 0 && in.currentOver.isEmpty();
        if (newOver) {
            require(in.lastOverBowlerId == null || d.bowlerId() != in.lastOverBowlerId,
                    "A bowler cannot bowl consecutive overs");
            Integer maxOvers = maxOversPerBowler(s);
            BowlerStats b = in.bowlers.get(d.bowlerId());
            require(maxOvers == null || b == null || b.legalBalls / 6 < maxOvers,
                    "Bowler has used all " + maxOvers + " overs");
        } else {
            require(d.bowlerId() == in.currentBowlerId, "Over must be completed by bowler " + in.currentBowlerId);
        }

        WicketType w = d.wicketType();
        if (w == null) {
            require(d.dismissedId() == null, "dismissedId given without a wicket");
            return;
        }
        require(d.dismissedId() != null, "Wicket needs the dismissed batter");
        long dismissed = d.dismissedId(); // unbox: comparing two Long objects with == compares references
        boolean strikerOut = dismissed == in.strikerId;
        boolean nonStrikerOut = dismissed == in.nonStrikerId;
        require(strikerOut || nonStrikerOut, "Dismissed player is not at the crease");
        if (nonStrikerOut) require(EITHER_BATTER.contains(w), w + " can only dismiss the striker");
        if (x == ExtrasType.NO_BALL || in.freeHitNext) {
            require(ON_NO_BALL_OR_FREE_HIT.contains(w), w + " is not possible off a no-ball or free hit");
        }
        if (x == ExtrasType.WIDE) require(ON_WIDE.contains(w), w + " is not possible off a wide");
        if (w == WicketType.CAUGHT || w == WicketType.BOWLED || w == WicketType.LBW || w == WicketType.STUMPED) {
            require(d.batRuns() == 0 && d.extraRuns() == 0 || w == WicketType.STUMPED && x == ExtrasType.WIDE,
                    w + " cannot have runs scored");
        }
    }

    /** One fifth of the innings, rounded up (T20: 4, ODI: 10). Null when overs are unlimited. */
    public static Integer maxOversPerBowler(MatchScoreState s) {
        return s.oversPerInnings == null ? null : (s.oversPerInnings + 4) / 5;
    }

    private static boolean inningsOver(MatchScoreState s, Innings in) {
        if (in.wickets >= WICKETS_FOR_ALL_OUT) return true;
        if (s.oversPerInnings != null && in.legalBalls >= s.oversPerInnings * 6) return true;
        return in.target != null && in.runs >= in.target;
    }

    private static void completeInnings(MatchScoreState s, Innings in) {
        in.completed = true;
        in.freeHitNext = false;
        in.currentOver.clear();
        if (in.number < s.maxInnings) {
            s.phase = Phase.AWAITING_INNINGS;
            return;
        }
        s.phase = Phase.COMPLETED;
        Innings first = s.innings.get(0);
        if (in.runs >= in.target) {
            int margin = WICKETS_FOR_ALL_OUT - in.wickets;
            s.result = new Result(ResultType.WIN_BY_WICKETS, in.battingTeamId, margin,
                    "won by " + margin + " wicket" + (margin == 1 ? "" : "s"));
        } else if (in.runs == first.runs) {
            s.result = new Result(ResultType.TIE, null, 0, "Match tied");
        } else {
            int margin = first.runs - in.runs;
            s.result = new Result(ResultType.WIN_BY_RUNS, first.battingTeamId, margin,
                    "won by " + margin + " run" + (margin == 1 ? "" : "s"));
        }
    }

    private static void swapStrike(Innings in) {
        Long t = in.strikerId;
        in.strikerId = in.nonStrikerId;
        in.nonStrikerId = t;
    }

    private static String ballLabel(ScoringEvent.Delivery d, int total, boolean freeHit) {
        String base;
        if (d.extrasType() == ExtrasType.WIDE) base = total + "wd";
        else if (d.extrasType() == ExtrasType.NO_BALL) base = total + "nb";
        else if (d.extrasType() == ExtrasType.BYE) base = total + "b";
        else if (d.extrasType() == ExtrasType.LEG_BYE) base = total + "lb";
        else base = String.valueOf(total);
        if (d.wicketType() != null) base = "W" + (total > 0 ? "+" + base : "");
        return freeHit ? base + "(fh)" : base;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new ScoringException(message);
    }
}
