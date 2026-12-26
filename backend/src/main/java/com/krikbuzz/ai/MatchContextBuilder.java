package com.krikbuzz.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.delivery.ExtrasType;
import com.krikbuzz.integration.cricket.CricketDataScorecardController;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEvent;
import com.krikbuzz.match.MatchEventRepository;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchEventType;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.player.Player;
import com.krikbuzz.player.PlayerRepository;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoreSnapshot;
import com.krikbuzz.scoring.ScoringEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Builds the factual text the model is allowed to use. Everything comes from stored match data; if a fact is
 * not here, the model is instructed to say it does not know.
 */
@Component
public class MatchContextBuilder {

    private static final String SCORECARD_CACHE_PREFIX = "cricketdata:scorecard:";

    private final MatchService matches;
    private final MatchEventStore store;
    private final MatchEventRepository events;
    private final PlayerRepository players;
    private final ObjectMapper mapper;
    private final StringRedisTemplate redis;

    public MatchContextBuilder(MatchService matches, MatchEventStore store, MatchEventRepository events,
                               PlayerRepository players, ObjectMapper mapper) {
        this(matches, store, events, players, mapper, null);
    }

    @Autowired
    public MatchContextBuilder(MatchService matches, MatchEventStore store, MatchEventRepository events,
                               PlayerRepository players, ObjectMapper mapper, StringRedisTemplate redis) {
        this.matches = matches;
        this.store = store;
        this.events = events;
        this.players = players;
        this.mapper = mapper;
        this.redis = redis;
    }

    public record Context(long matchId, long sequence, String text) {
    }

    @Transactional(readOnly = true)
    public Context build(long matchId) {
        Match m = matches.require(matchId);
        MatchScoreState s = store.currentState(matchId);
        long seq = store.lastSequence(matchId);
        StringBuilder sb = new StringBuilder();
        String home = m.getHomeTeam().getName(), away = m.getAwayTeam().getName();
        sb.append("MATCH: ").append(home).append(" vs ").append(away).append('\n');
        sb.append("DATA SOURCE: ").append(m.getSource() == MatchSource.SIMULATED
                ? "SIMULATED demo match (not a real fixture)" : "Real match data from CricketData (score summaries only)").append('\n');
        sb.append("FORMAT: ").append(m.getFormat())
                .append(m.getOversPerInnings() == null ? "" : ", " + m.getOversPerInnings() + " overs per innings").append('\n');
        if (m.getVenue() != null) sb.append("VENUE: ").append(m.getVenue()).append('\n');
        sb.append("STATUS: ").append(m.getStatus()).append('\n');
        if (m.getResultText() != null) sb.append("RESULT: ").append(m.getResultText()).append('\n');
        // real matches carry the toss on the match row (from match_info); simulated ones in the event state below
        boolean stateHasToss = s != null && s.tossWinnerTeamId != null;
        if (!stateHasToss && m.getTossWinner() != null && m.getTossDecision() != null) {
            sb.append("TOSS: ").append(m.getTossWinner().getName()).append(" won and chose to ")
                    .append(m.getTossDecision().name().toLowerCase(Locale.ROOT)).append('\n');
        }

        if (s == null) return new Context(matchId, seq, sb.append("No score data yet.\n").toString());
        if (s.snapshot != null) appendSnapshot(sb, s.snapshot);
        if (m.getSource() == MatchSource.CRICKETDATA && m.getExternalId() != null) {
            appendCachedScorecard(sb, m.getExternalId());
        }
        if (s.innings.isEmpty()) {
            if (s.snapshot == null) sb.append("Play has not started.\n");
            return new Context(matchId, seq, sb.toString());
        }

        Map<Long, String> names = names(s);
        Function<Long, String> n = id -> id == null ? "-" : names.getOrDefault(id, "Player " + id);
        Map<Long, String> teamNames = Map.of(m.getHomeTeam().getId(), home, m.getAwayTeam().getId(), away);
        if (s.tossWinnerTeamId != null) {
            sb.append("TOSS: ").append(teamNames.get(s.tossWinnerTeamId)).append(" won and chose to ")
                    .append(s.tossDecision.toLowerCase(Locale.ROOT)).append('\n');
        }
        for (MatchScoreState.Innings in : s.innings) {
            sb.append("\nINNINGS ").append(in.number).append(": ").append(teamNames.get(in.battingTeamId))
                    .append(' ').append(in.runs).append('/').append(in.wickets).append(" in ").append(in.oversText())
                    .append(" overs").append(in.completed ? " (completed)" : " (in progress)").append('\n');
            sb.append("  Extras: ").append(in.extras.total()).append(" (wd ").append(in.extras.wides).append(", nb ")
                    .append(in.extras.noBalls).append(", b ").append(in.extras.byes).append(", lb ").append(in.extras.legByes).append(")\n");
            if (in.target != null) {
                sb.append("  Target: ").append(in.target);
                if (!in.completed && s.oversPerInnings != null) {
                    int need = in.target - in.runs, balls = s.oversPerInnings * 6 - in.legalBalls;
                    sb.append(" | need ").append(need).append(" from ").append(balls).append(" balls");
                    if (balls > 0) sb.append(String.format(Locale.ROOT, " (required rate %.2f)", need * 6.0 / balls));
                }
                sb.append('\n');
            }
            sb.append("  Batting:\n");
            for (Long id : in.battingOrder) {
                MatchScoreState.BatterStats b = in.batters.get(id);
                sb.append("   ").append(n.apply(id)).append(' ').append(b.runs).append(" (").append(b.balls).append("b, ")
                        .append(b.fours).append("x4, ").append(b.sixes).append("x6) ");
                if (b.out) sb.append("out ").append(b.dismissal.name().toLowerCase(Locale.ROOT).replace('_', ' '))
                        .append(b.dismissedBy == null ? "" : " b " + n.apply(b.dismissedBy));
                else sb.append(id.equals(in.strikerId) ? "not out*" : "not out");
                sb.append('\n');
            }
            sb.append("  Bowling:\n");
            for (Long id : in.bowlingOrder) {
                MatchScoreState.BowlerStats b = in.bowlers.get(id);
                sb.append("   ").append(n.apply(id)).append(' ').append(b.legalBalls / 6).append('.').append(b.legalBalls % 6)
                        .append("-").append(b.maidens).append('-').append(b.runsConceded).append('-').append(b.wickets).append('\n');
            }
            if (!in.fallOfWickets.isEmpty()) {
                sb.append("  Fall of wickets: ").append(in.fallOfWickets.stream()
                        .map(f -> f.runs() + "-" + f.wicket() + " (" + n.apply(f.batterId()) + ", " + f.overs() + ")")
                        .collect(Collectors.joining(", "))).append('\n');
            }
        }
        if (s.result != null) sb.append("\nFINAL: ").append(m.getResultText() != null ? m.getResultText() : s.result.text()).append('\n');
        appendRecentBalls(sb, matchId, seq, n);
        return new Context(matchId, seq, sb.toString());
    }

    private void appendSnapshot(StringBuilder sb, ScoreSnapshot snap) {
        sb.append("LATEST PROVIDER SCORE (").append(snap.capturedAt()).append("):\n");
        snap.lines().forEach(l -> sb.append("  ").append(l.inning()).append(": ").append(l.runs()).append('/')
                .append(l.wickets()).append(" (").append(l.overs()).append(" ov)\n"));
        if (snap.statusText() != null) sb.append("  Provider status: ").append(snap.statusText()).append('\n');
    }

    private void appendCachedScorecard(StringBuilder sb, String externalId) {
        if (redis == null) return;
        try {
            String raw = redis.opsForValue().get(SCORECARD_CACHE_PREFIX + externalId);
            if (raw == null || raw.isBlank()) return;
            CricketDataScorecardController.ScorecardResponse sc =
                    mapper.readValue(raw, CricketDataScorecardController.ScorecardResponse.class);
            if (!sc.available() || sc.innings() == null || sc.innings().isEmpty()) return;
            sb.append("\nFULL OFFICIAL SCORECARD (from CricketData):\n");
            for (var inn : sc.innings()) {
                sb.append("\nINNINGS: ").append(inn.inning()).append(' ')
                        .append(inn.runs()).append('/').append(inn.wickets() == null ? 0 : inn.wickets())
                        .append(" (").append(inn.overs() == null ? "-" : inn.overs()).append(" ov)");
                if (inn.extras() != null) sb.append(" | Extras: ").append(inn.extras());
                sb.append('\n');
                sb.append("  Batting:\n");
                for (var b : inn.batting()) {
                    sb.append("   ").append(b.name()).append(' ').append(b.runs()).append(" (")
                            .append(b.balls()).append("b, ").append(b.fours()).append("x4, ")
                            .append(b.sixes()).append("x6, SR ").append(String.format(Locale.ROOT, "%.1f", b.strikeRate()))
                            .append(") ").append(b.notOut() ? "not out" : b.dismissal()).append('\n');
                }
                if (inn.bowling() != null && !inn.bowling().isEmpty()) {
                    sb.append("  Bowling:\n");
                    for (var bw : inn.bowling()) {
                        sb.append("   ").append(bw.name()).append(' ').append(bw.overs()).append('-')
                                .append(bw.maidens()).append('-').append(bw.runs()).append('-').append(bw.wickets())
                                .append(" (Econ ").append(String.format(Locale.ROOT, "%.2f", bw.economy()))
                                .append(", wd ").append(bw.wides()).append(", nb ").append(bw.noBalls()).append(")\n");
                    }
                }
            }
        } catch (Exception ignored) {
            // Do not fail AI context generation if Redis cache is unavailable
        }
    }

    private void appendRecentBalls(StringBuilder sb, long matchId, long seq, Function<Long, String> n) {
        List<MatchEvent> recent = events.findByMatchIdAndSequenceGreaterThanOrderBySequenceAsc(matchId,
                Math.max(0, seq - 40), PageRequest.of(0, 40));
        List<String> lines = new ArrayList<>();
        for (MatchEvent e : recent) {
            if (e.getEventType() != MatchEventType.DELIVERY) continue;
            try {
                ScoringEvent.Delivery d = (ScoringEvent.Delivery) mapper.readValue(e.getPayload(), ScoringEvent.class);
                lines.add("#" + e.getSequence() + " " + describe(d, n));
            } catch (Exception ignored) {
                // skip unreadable payloads
            }
        }
        if (lines.isEmpty()) return;
        sb.append("\nRECENT DELIVERIES (oldest first):\n");
        lines.subList(Math.max(0, lines.size() - 12), lines.size()).forEach(l -> sb.append("  ").append(l).append('\n'));
    }

    static String describe(ScoringEvent.Delivery d, Function<Long, String> n) {
        StringBuilder sb = new StringBuilder(n.apply(d.bowlerId())).append(" to ").append(n.apply(d.strikerId())).append(": ");
        ExtrasType x = d.extrasType();
        if (x == ExtrasType.WIDE) sb.append("wide").append(d.extraRuns() > 0 ? " +" + d.extraRuns() : "");
        else if (x == ExtrasType.NO_BALL) sb.append("no-ball, ").append(d.batRuns()).append(" off the bat");
        else if (x == ExtrasType.BYE || x == ExtrasType.LEG_BYE) sb.append(d.extraRuns()).append(x == ExtrasType.BYE ? " bye(s)" : " leg bye(s)");
        else sb.append(d.batRuns() == 0 ? "no run" : d.batRuns() == 4 ? "FOUR" : d.batRuns() == 6 ? "SIX" : d.batRuns() + " run(s)");
        if (d.wicketType() != null) {
            sb.append(", WICKET ").append(d.wicketType().name().toLowerCase(Locale.ROOT).replace('_', ' '))
                    .append(" (").append(n.apply(d.dismissedId())).append(" out)");
        }
        return sb.toString();
    }

    private Map<Long, String> names(MatchScoreState s) {
        Set<Long> ids = new HashSet<>();
        s.squads.values().forEach(ids::addAll);
        return players.findAllById(ids).stream().collect(Collectors.toMap(Player::getId, Player::getFullName));
    }
}
