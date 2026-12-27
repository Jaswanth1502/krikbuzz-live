package com.krikbuzz.ml;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEventAppended;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchEventType;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.match.SnapshotInnings;
import com.krikbuzz.prediction.WinPrediction;
import com.krikbuzz.prediction.WinPredictionRepository;
import com.krikbuzz.scoring.LiveScore;
import com.krikbuzz.scoring.ScoreSnapshot;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * After each committed delivery (or, for real matches, each new provider score) of a 20-over match, asks the ML service for the batting side's win chance,
 * stores it as the home/away probability and broadcasts it on {@code /topic/matches/{id}/win-probability}.
 * One worker keeps updates in order; if the ML service lags, updates are skipped rather than queued forever.
 */
@Component
public class WinProbabilityListener {

    private static final Logger log = LoggerFactory.getLogger(WinProbabilityListener.class);

    private static final int WAKE_RETRIES = 9;
    private static final Duration GIVE_UP_FOR = Duration.ofMinutes(10);

    private final MlClient ml;
    private final MlProperties props;
    private final MatchRepository matches;
    private final WinPredictionRepository predictions;
    private final MatchEventStore store;
    private final SimpMessagingTemplate messaging;
    /** Only used by the worker thread. */
    private Instant noWaitUntil = Instant.MIN;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256), r -> {
        Thread t = new Thread(r, "ml-win-probability");
        t.setDaemon(true);
        return t;
    });

    public WinProbabilityListener(MlClient ml, MlProperties props, MatchRepository matches, WinPredictionRepository predictions,
                                  MatchEventStore store, SimpMessagingTemplate messaging) {
        this.ml = ml;
        this.props = props;
        this.matches = matches;
        this.predictions = predictions;
        this.store = store;
        this.messaging = messaging;
    }

    public record WinProbabilityUpdate(long matchId, long sequence, double homeWinProbability,
                                       double awayWinProbability, String modelVersion, boolean evaluated) {
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommitted(MatchEventAppended e) {
        if (!ml.isEnabled()) return;
        boolean ball = e.type() == MatchEventType.DELIVERY && e.score() != null && e.score().innings() != null
                && e.score().innings() <= 2;
        if (!ball && e.type() != MatchEventType.SCORE_SNAPSHOT) return;
        try {
            worker.execute(() -> handle(e));
        } catch (RejectedExecutionException full) {
            log.debug("Win probability queue full; skipping match {} seq {}", e.matchId(), e.sequence());
        }
    }

    void handle(MatchEventAppended e) {
        try {
            Match m = matches.findWithTeamsById(e.matchId()).orElse(null);
            if (m == null || m.getOversPerInnings() == null || m.getOversPerInnings() != 20) return;
            if (e.type() == MatchEventType.SCORE_SNAPSHOT) {
                handleSnapshot(e, m);
                return;
            }
            LiveScore s = e.score();
            String[] ov = s.overs().split("\\.");
            int legalBalls = Integer.parseInt(ov[0]) * 6 + Integer.parseInt(ov[1]);
            MlClient.WinProbability p = askAwake(s.innings(), s.runs(), s.wickets(), legalBalls,
                    s.innings() == 2 ? s.target() : null, false);
            save(e, m, s.battingTeamId(), p);
        } catch (Exception ex) {
            log.warn("Win probability for match {} seq {} failed: {}", e.matchId(), e.sequence(), ex.getMessage());
        }
    }

    /** Real matches: the same model, fed with the score line of a provider update instead of a delivery. */
    private void handleSnapshot(MatchEventAppended e, Match m) throws InterruptedException {
        List<ScoreSnapshot> history = store.snapshots(m.getId(), e.sequence());
        if (history.isEmpty()) return;
        ScoreSnapshot latest = history.getLast();
        // a match first seen after it ended has no story to plot
        if (m.getStatus() == MatchStatus.COMPLETED && !predictions.existsByMatchId(m.getId())) return;
        if (history.stream().anyMatch(h -> isShortened(h.statusText()))) return;
        Long first = SnapshotInnings.firstBattingTeamId(m, history);
        if (first == null) return;
        long second = first.equals(m.getHomeTeam().getId()) ? m.getAwayTeam().getId() : m.getHomeTeam().getId();
        Map<Long, SnapshotInnings.Score> scores = SnapshotInnings.scores(m, latest);
        SnapshotInnings.Score firstScore = scores.get(first);
        SnapshotInnings.Score chase = scores.get(second);
        if (firstScore == null) return;
        SnapshotInnings.Score now = chase != null ? chase : firstScore;
        if (now.legalBalls() < 0 || now.legalBalls() > 120) return;
        MlClient.WinProbability p = askAwake(chase != null ? 2 : 1, now.runs(), now.wickets(), now.legalBalls(),
                chase != null ? firstScore.runs() + 1 : null, isWomens(m));
        save(e, m, chase != null ? second : first, p);
    }

    /**
     * A free host puts the ML service to sleep after 15 quiet minutes and needs up to a minute to wake it, so a
     * failed call is repeated for a while. When that does not help, the next updates get one try each for 10 minutes.
     */
    private MlClient.WinProbability askAwake(int innings, int runs, int wickets, int legalBalls, Integer target,
                                             boolean women) throws InterruptedException {
        for (int attempt = 1; ; attempt++) {
            try {
                MlClient.WinProbability p = ml.winProbability(innings, runs, wickets, legalBalls, target, women);
                noWaitUntil = Instant.MIN;
                return p;
            } catch (MlClient.MlUnavailableException e) {
                if (!e.temporary() || Instant.now().isBefore(noWaitUntil)) throw e;
                if (attempt > WAKE_RETRIES) {
                    noWaitUntil = Instant.now().plus(GIVE_UP_FOR);
                    throw e;
                }
                Thread.sleep(props.wakeRetryDelay().toMillis());
            }
        }
    }

    /** The model only knows full 20-over games, and the revised target is not in the feed. */
    static boolean isShortened(String statusText) {
        if (statusText == null) return false;
        String s = statusText.toLowerCase(Locale.ROOT);
        return s.contains("reduced") || s.contains("dls") || s.contains("d/l") || s.contains("revised");
    }

    private static boolean isWomens(Match m) {
        return m.getHomeTeam().getName().toLowerCase(Locale.ROOT).contains("women");
    }

    private void save(MatchEventAppended e, Match m, long battingTeamId, MlClient.WinProbability p) {
        try {
            double home = battingTeamId == m.getHomeTeam().getId()
                    ? p.battingTeamWinProbability() : 1 - p.battingTeamWinProbability();
            WinPrediction w = new WinPrediction();
            w.setMatch(m);
            w.setEventSequence(e.sequence());
            w.setHomeWinProb(BigDecimal.valueOf(home).setScale(4, RoundingMode.HALF_UP));
            w.setAwayWinProb(BigDecimal.ONE.subtract(w.getHomeWinProb()));
            w.setModelVersion(p.modelVersion());
            w.setEvaluated(p.evaluated());
            predictions.save(w);
            messaging.convertAndSend("/topic/matches/" + e.matchId() + "/win-probability",
                    new WinProbabilityUpdate(e.matchId(), e.sequence(), w.getHomeWinProb().doubleValue(),
                            w.getAwayWinProb().doubleValue(), p.modelVersion(), p.evaluated()));
        } catch (org.springframework.dao.DataIntegrityViolationException dup) {
            // already stored for this sequence and model version
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
