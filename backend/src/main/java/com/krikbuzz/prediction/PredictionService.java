package com.krikbuzz.prediction;

import com.krikbuzz.common.ConflictException;
import com.krikbuzz.leaderboard.LeaderboardService;
import com.krikbuzz.match.InvalidMatchException;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchLifecycle;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.match.SnapshotInnings;
import com.krikbuzz.player.PlayerRepository;
import com.krikbuzz.prediction.PredictionDtos.CrowdSummary;
import com.krikbuzz.prediction.PredictionDtos.PredictionHistoryItem;
import com.krikbuzz.prediction.PredictionDtos.PredictionResponse;
import com.krikbuzz.prediction.PredictionDtos.VoteShare;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoreSnapshot;
import com.krikbuzz.simulator.SimulatorConfigRepository;
import com.krikbuzz.user.User;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class PredictionService {

    private static final Logger log = LoggerFactory.getLogger(PredictionService.class);

    private final PredictionRepository predictions;
    private final MatchService matchService;
    private final MatchEventStore store;
    private final PlayerRepository players;
    private final SimulatorConfigRepository simConfigs;
    private final LeaderboardService leaderboard;
    private final EntityManager em;
    private final Clock clock;

    public PredictionService(PredictionRepository predictions, MatchService matchService, MatchEventStore store,
                             PlayerRepository players, SimulatorConfigRepository simConfigs,
                             LeaderboardService leaderboard, EntityManager em, Clock clock) {
        this.predictions = predictions;
        this.matchService = matchService;
        this.store = store;
        this.players = players;
        this.simConfigs = simConfigs;
        this.leaderboard = leaderboard;
        this.em = em;
        this.clock = clock;
    }

    /** Creates or changes the user's prediction of one type, while the match is still open. */
    @Transactional
    public PredictionResponse submit(long userId, long matchId, PredictionType type, String rawValue) {
        Match match = matchService.require(matchId);
        if (!isOpen(match)) throw new ConflictException("Predictions for this match are locked");
        String value = validate(match, type, rawValue.trim());
        Prediction p = predictions.findByUserIdAndMatchIdAndPredictionType(userId, matchId, type).orElseGet(() -> {
            Prediction n = new Prediction();
            n.setUser(em.getReference(User.class, userId));
            n.setMatch(match);
            n.setPredictionType(type);
            return n;
        });
        p.setPredictedValue(value);
        return PredictionResponse.from(predictions.saveAndFlush(p));
    }

    @Transactional(readOnly = true)
    public List<PredictionResponse> mine(long userId, long matchId) {
        return predictions.findByUserIdAndMatchId(userId, matchId).stream().map(PredictionResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public Page<PredictionHistoryItem> history(long userId, Pageable pageable) {
        Page<Prediction> page = predictions.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        Set<Long> playerIds = page.stream()
                .filter(p -> p.getPredictionType() == PredictionType.TOP_SCORER
                        || p.getPredictionType() == PredictionType.TOP_WICKET_TAKER)
                .map(p -> Long.valueOf(p.getPredictedValue())).collect(Collectors.toSet());
        Map<Long, String> playerNames = players.findAllById(playerIds).stream()
                .collect(Collectors.toMap(p -> p.getId(), p -> p.getFullName()));
        return page.map(p -> new PredictionHistoryItem(p.getId(), p.getMatch().getId(),
                p.getMatch().getHomeTeam().getName(), p.getMatch().getAwayTeam().getName(), p.getPredictionType(),
                p.getPredictedValue(), valueLabel(p, playerNames), p.getStatus(), p.getPointsAwarded(),
                p.getCreatedAt()));
    }

    private static String valueLabel(Prediction p, Map<Long, String> playerNames) {
        String value = p.getPredictedValue();
        return switch (p.getPredictionType()) {
            case MATCH_WINNER -> value.equals(String.valueOf(p.getMatch().getHomeTeam().getId()))
                    ? p.getMatch().getHomeTeam().getName() : p.getMatch().getAwayTeam().getName();
            case TOP_SCORER, TOP_WICKET_TAKER -> playerNames.getOrDefault(Long.valueOf(value), "Unknown player");
            case FIRST_INNINGS_SCORE -> value + " runs";
        };
    }

    @Transactional(readOnly = true)
    public CrowdSummary crowd(long matchId) {
        Match match = matchService.require(matchId);
        List<VoteShare> winner = predictions.countByValue(matchId, PredictionType.MATCH_WINNER).stream()
                .map(v -> new VoteShare(v.getValue(), v.getVotes())).toList();
        return new CrowdSummary(matchId, isOpen(match), winner);
    }

    /** Open = not started yet, and the scheduled start (if any) is in the future. */
    boolean isOpen(Match m) {
        if (m.getStatus() != MatchStatus.SCHEDULED) return false;
        return m.getScheduledStart() == null || clock.instant().isBefore(m.getScheduledStart());
    }

    private String validate(Match m, PredictionType type, String value) {
        switch (type) {
            case MATCH_WINNER -> {
                long id = parseId(value);
                if (id != m.getHomeTeam().getId() && id != m.getAwayTeam().getId()) {
                    throw new InvalidMatchException("Winner must be one of the two teams");
                }
                return Long.toString(id);
            }
            case TOP_SCORER, TOP_WICKET_TAKER -> {
                if (m.getSource() == MatchSource.CRICKETDATA) {
                    throw new InvalidMatchException("Player predictions are only available for simulated matches");
                }
                long id = parseId(value);
                if (!eligiblePlayers(m).contains(id)) throw new InvalidMatchException("Player is not in either XI");
                return Long.toString(id);
            }
            case FIRST_INNINGS_SCORE -> {
                if (m.getSource() == MatchSource.CRICKETDATA && m.getOversPerInnings() == null) {
                    throw new InvalidMatchException("Score predictions are only available for limited-overs matches");
                }
                int runs;
                try {
                    runs = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    throw new InvalidMatchException("Score must be a whole number");
                }
                if (runs < 0 || runs > 600) throw new InvalidMatchException("Score must be between 0 and 600");
                return Integer.toString(runs);
            }
        }
        throw new IllegalStateException();
    }

    /** First-innings total of a real match from its stored scores; null (void) when there was no result or it is unknown. */
    private Integer providerFirstInningsRuns(Match m) {
        boolean tied = m.getResultText() != null && m.getResultText().toLowerCase(java.util.Locale.ROOT).contains("tie");
        if (m.getOversPerInnings() == null || (m.getWinner() == null && !tied)) return null;
        List<ScoreSnapshot> history = store.snapshots(m.getId(), Long.MAX_VALUE);
        Long first = SnapshotInnings.firstBattingTeamId(m, history);
        if (first == null || history.isEmpty()) return null;
        SnapshotInnings.Score score = SnapshotInnings.scores(m, history.getLast()).get(first);
        return score == null ? null : score.runs();
    }

    private Set<Long> eligiblePlayers(Match m) {
        return simConfigs.findById(m.getId())
                .map(c -> java.util.stream.Stream.concat(c.getHomeXi().stream(), c.getAwayXi().stream())
                        .collect(Collectors.toSet()))
                .orElseGet(() -> java.util.stream.Stream.of(m.getHomeTeam().getId(), m.getAwayTeam().getId())
                        .flatMap(t -> players.findByTeamIdOrderByFullNameAsc(t).stream())
                        .map(p -> p.getId()).collect(Collectors.toSet()));
    }

    private static long parseId(String v) {
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            throw new InvalidMatchException("Value must be an id");
        }
    }

    // ------------------------------------------------------------------ lifecycle (same transaction as the status change)

    @EventListener
    public void onLive(MatchLifecycle.WentLive e) {
        int locked = predictions.lockOpen(e.matchId(), clock.instant());
        if (locked > 0) log.info("Locked {} predictions for match {}", locked, e.matchId());
    }

    @EventListener
    public void onCompleted(MatchLifecycle.Completed e) {
        predictions.lockOpen(e.matchId(), clock.instant());
        Match m = matchService.require(e.matchId());
        MatchScoreState s = m.getSource() == MatchSource.SIMULATED ? store.currentState(m.getId()) : null;
        boolean tie = s != null && s.result != null && s.result.winnerTeamId() == null;
        PredictionScoring.Outcome outcome = m.getSource() == MatchSource.SIMULATED
                ? PredictionScoring.Outcome.fromState(m.getWinner() == null ? null : m.getWinner().getId(), tie, s)
                : new PredictionScoring.Outcome(m.getWinner() == null ? null : m.getWinner().getId(), false,
                        null, null, providerFirstInningsRuns(m));
        Instant now = clock.instant();
        List<Prediction> toSettle = predictions.findByMatchIdAndStatusIn(m.getId(),
                EnumSet.of(PredictionStatus.OPEN, PredictionStatus.LOCKED));
        for (Prediction p : toSettle) {
            PredictionScoring.Settlement r = PredictionScoring.settle(p.getPredictionType(), p.getPredictedValue(), outcome);
            p.setStatus(r.status());
            p.setPointsAwarded(r.points());
            p.setSettledAt(now);
            if (r.status() != PredictionStatus.VOID) {
                Long tournamentId = m.getTournament() == null ? null : m.getTournament().getId();
                leaderboard.record(p.getUser().getId(), m.getId(), tournamentId, r.points(),
                        r.status() == PredictionStatus.WON);
            }
        }
        log.info("Settled {} predictions for match {}", toSettle.size(), m.getId());
    }
}
