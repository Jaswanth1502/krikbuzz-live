package com.krikbuzz.player;

import com.krikbuzz.common.ResourceNotFoundException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Career numbers computed from stored deliveries. Only matches with ball-by-ball data count (today that is the
 * simulator; CricketData's free plan gives score snapshots, not deliveries), and the response says so.
 */
@Service
public class PlayerStatsService {

    private static final String BATTING = """
            SELECT i.id AS innings_id, i.match_id, MIN(d.id) AS first_ball,
                   SUM(CASE WHEN d.batter_id = :id THEN d.runs_batter ELSE 0 END) AS runs,
                   COUNT(*) FILTER (WHERE d.batter_id = :id AND (d.extras_type IS NULL OR d.extras_type <> 'WIDE')) AS balls,
                   COUNT(*) FILTER (WHERE d.batter_id = :id AND d.runs_batter = 4) AS fours,
                   COUNT(*) FILTER (WHERE d.batter_id = :id AND d.runs_batter = 6) AS sixes,
                   BOOL_OR(d.dismissed_player_id = :id) AS out
            FROM deliveries d JOIN innings i ON i.id = d.innings_id
            WHERE d.batter_id = :id OR d.dismissed_player_id = :id
            GROUP BY i.id, i.match_id ORDER BY first_ball""";

    private static final String BOWLING = """
            SELECT i.id AS innings_id, i.match_id, MIN(d.id) AS first_ball,
                   COUNT(*) FILTER (WHERE d.legal) AS balls,
                   SUM(d.runs_batter + CASE WHEN d.extras_type IN ('WIDE', 'NO_BALL') THEN d.extras_runs ELSE 0 END) AS runs,
                   COUNT(*) FILTER (WHERE d.wicket_type IN ('BOWLED', 'CAUGHT', 'LBW', 'STUMPED', 'HIT_WICKET')) AS wickets
            FROM deliveries d JOIN innings i ON i.id = d.innings_id
            WHERE d.bowler_id = :id
            GROUP BY i.id, i.match_id ORDER BY first_ball""";

    private final NamedParameterJdbcTemplate jdbc;
    private final PlayerRepository players;

    public PlayerStatsService(NamedParameterJdbcTemplate jdbc, PlayerRepository players) {
        this.jdbc = jdbc;
        this.players = players;
    }

    public record BattingInnings(long matchId, int runs, int balls, int fours, int sixes, boolean out) {
    }

    public record BowlingSpell(long matchId, int balls, int runs, int wickets) {
    }

    public record Batting(int innings, int runs, int balls, int outs, int fours, int sixes, int highest,
                          Double average, Double strikeRate) {
    }

    public record Bowling(int innings, int balls, int runs, int wickets, Double economy, Double average,
                          String best) {
    }

    public record PlayerStats(long playerId, int matches, Batting batting, Bowling bowling,
                              List<BattingInnings> recentBatting, List<BowlingSpell> recentBowling, String dataNote) {
    }

    @Transactional(readOnly = true)
    public List<BattingInnings> battingHistory(long playerId) {
        return jdbc.query(BATTING, Map.of("id", playerId), (rs, n) -> new BattingInnings(rs.getLong("match_id"),
                rs.getInt("runs"), rs.getInt("balls"), rs.getInt("fours"), rs.getInt("sixes"), rs.getBoolean("out")));
    }

    @Transactional(readOnly = true)
    public List<BowlingSpell> bowlingHistory(long playerId) {
        return jdbc.query(BOWLING, Map.of("id", playerId), (rs, n) -> new BowlingSpell(rs.getLong("match_id"),
                rs.getInt("balls"), rs.getInt("runs"), rs.getInt("wickets")));
    }

    @Transactional(readOnly = true)
    public PlayerStats stats(long playerId) {
        if (!players.existsById(playerId)) throw new ResourceNotFoundException("Player", playerId);
        List<BattingInnings> bat = battingHistory(playerId);
        List<BowlingSpell> bowl = bowlingHistory(playerId);
        int runs = bat.stream().mapToInt(BattingInnings::runs).sum();
        int balls = bat.stream().mapToInt(BattingInnings::balls).sum();
        int outs = (int) bat.stream().filter(BattingInnings::out).count();
        Batting batting = new Batting(bat.size(), runs, balls, outs, bat.stream().mapToInt(BattingInnings::fours).sum(),
                bat.stream().mapToInt(BattingInnings::sixes).sum(), bat.stream().mapToInt(BattingInnings::runs).max().orElse(0),
                outs == 0 ? null : round(runs / (double) outs), balls == 0 ? null : round(runs * 100.0 / balls));
        int bBalls = bowl.stream().mapToInt(BowlingSpell::balls).sum();
        int bRuns = bowl.stream().mapToInt(BowlingSpell::runs).sum();
        int wkts = bowl.stream().mapToInt(BowlingSpell::wickets).sum();
        String best = bowl.stream()
                .max((a, b) -> a.wickets() != b.wickets() ? Integer.compare(a.wickets(), b.wickets()) : Integer.compare(b.runs(), a.runs()))
                .map(s -> s.wickets() + "/" + s.runs()).orElse(null);
        Bowling bowling = new Bowling(bowl.size(), bBalls, bRuns, wkts, bBalls == 0 ? null : round(bRuns * 6.0 / bBalls),
                wkts == 0 ? null : round(bRuns / (double) wkts), best);
        long matches = java.util.stream.Stream.concat(bat.stream().map(BattingInnings::matchId), bowl.stream().map(BowlingSpell::matchId))
                .distinct().count();
        return new PlayerStats(playerId, (int) matches, batting, bowling, last(bat, 10), last(bowl, 10),
                "Computed from matches with stored ball-by-ball data (simulated matches and any provider deliveries).");
    }

    private static <T> List<T> last(List<T> list, int n) {
        return List.copyOf(list.subList(Math.max(0, list.size() - n), list.size()));
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
