package com.krikbuzz.match;

import com.krikbuzz.scoring.ScoreSnapshot;
import com.krikbuzz.team.Team;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads who batted first, and each side's score, from the score snapshots of a real limited-overs match.
 * CricketData labels lines by team, not by batting order, so the order comes from the toss, then from which side
 * had a score first, then from the result text. When none of these is conclusive the order stays unknown (null).
 */
public final class SnapshotInnings {

    private static final Pattern LABEL = Pattern.compile("^(.*?)\\s+innings?\\s*(\\d+)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WON_BY = Pattern.compile("\\bwon by\\b.*\\b(runs?|wkts?|wickets?)\\b");

    private SnapshotInnings() {
    }

    /** One side's first-innings score. {@code legalBalls} is -1 when the provider sent no usable overs. */
    public record Score(int runs, int wickets, int legalBalls) {
    }

    /** First-innings scores by team id. Sides that have not batted yet are absent. */
    public static Map<Long, Score> scores(Match m, ScoreSnapshot s) {
        Map<Long, Score> out = new HashMap<>();
        if (s == null || s.lines() == null) return out;
        ScoreSnapshot.Line combined = null;
        for (ScoreSnapshot.Line l : s.lines()) {
            String label = l.inning() == null ? "" : l.inning().trim();
            Matcher matcher = LABEL.matcher(label);
            boolean labelled = matcher.matches();
            if (labelled && matcher.group(2) != null && !matcher.group(2).equals("1")) continue;
            String name = labelled ? matcher.group(1) : label;
            if (name.contains(",")) { // provider quirk: "TeamA,TeamB Inning 1" is the side not listed separately
                combined = l;
                continue;
            }
            Team t = team(m, name);
            if (t != null) put(out, t.getId(), l);
        }
        if (combined != null && out.size() == 1) {
            long home = m.getHomeTeam().getId();
            put(out, out.containsKey(home) ? m.getAwayTeam().getId() : home, combined);
        }
        return out;
    }

    /** The side that batted first, or null when it cannot be told. {@code snapshots} must be oldest first. */
    public static Long firstBattingTeamId(Match m, List<ScoreSnapshot> snapshots) {
        long home = m.getHomeTeam().getId();
        long away = m.getAwayTeam().getId();
        if (m.getTossWinner() != null && m.getTossDecision() != null) {
            long toss = m.getTossWinner().getId();
            return m.getTossDecision() == TossDecision.BAT ? toss : toss == home ? away : home;
        }
        for (ScoreSnapshot s : snapshots) {
            Map<Long, Score> scores = scores(m, s);
            if (scores.size() == 1) return scores.keySet().iterator().next();
            if (scores.size() == 2) break;
        }
        if (m.getWinner() != null && m.getResultText() != null) {
            Matcher won = WON_BY.matcher(m.getResultText().toLowerCase(Locale.ROOT));
            if (won.find()) {
                long winner = m.getWinner().getId();
                return won.group(1).startsWith("run") ? winner : winner == home ? away : home;
            }
        }
        return null;
    }

    /** "12.5" to 77; -1 when missing or malformed. */
    static int legalBalls(String overs) {
        if (overs == null || !overs.trim().matches("\\d{1,3}(\\.[0-6])?")) return -1;
        String[] p = overs.trim().split("\\.");
        return Integer.parseInt(p[0]) * 6 + (p.length > 1 ? Integer.parseInt(p[1]) : 0);
    }

    private static void put(Map<Long, Score> out, long teamId, ScoreSnapshot.Line l) {
        int balls = legalBalls(l.overs());
        if (balls == 0 && l.runs() == 0 && l.wickets() == 0) return;
        out.put(teamId, new Score(l.runs(), l.wickets(), balls));
    }

    private static Team team(Match m, String name) {
        String n = name.trim().toLowerCase(Locale.ROOT);
        String home = m.getHomeTeam().getName().trim().toLowerCase(Locale.ROOT);
        String away = m.getAwayTeam().getName().trim().toLowerCase(Locale.ROOT);
        if (n.equals(home)) return m.getHomeTeam();
        if (n.equals(away)) return m.getAwayTeam();
        return null;
    }
}
