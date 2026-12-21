package com.krikbuzz.ml;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEventAppended;
import com.krikbuzz.match.MatchEventType;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.prediction.WinPrediction;
import com.krikbuzz.prediction.WinPredictionRepository;
import com.krikbuzz.scoring.LiveScore;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * After each committed delivery of a 20-over match, asks the ML service for the batting side's win chance,
 * stores it as the home/away probability and broadcasts it on {@code /topic/matches/{id}/win-probability}.
 * One worker keeps updates in order; if the ML service lags, updates are skipped rather than queued forever.
 */
@Component
public class WinProbabilityListener {

    private static final Logger log = LoggerFactory.getLogger(WinProbabilityListener.class);

    private final MlClient ml;
    private final MatchRepository matches;
    private final WinPredictionRepository predictions;
    private final SimpMessagingTemplate messaging;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256), r -> {
        Thread t = new Thread(r, "ml-win-probability");
        t.setDaemon(true);
        return t;
    });

    public WinProbabilityListener(MlClient ml, MatchRepository matches, WinPredictionRepository predictions,
                                  SimpMessagingTemplate messaging) {
        this.ml = ml;
        this.matches = matches;
        this.predictions = predictions;
        this.messaging = messaging;
    }

    public record WinProbabilityUpdate(long matchId, long sequence, double homeWinProbability,
                                       double awayWinProbability, String modelVersion, boolean evaluated) {
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommitted(MatchEventAppended e) {
        if (!ml.isEnabled() || e.type() != MatchEventType.DELIVERY || e.score() == null || e.score().innings() == null
                || e.score().innings() > 2) return;
        try {
            worker.execute(() -> handle(e));
        } catch (RejectedExecutionException full) {
            log.debug("Win probability queue full; skipping match {} seq {}", e.matchId(), e.sequence());
        }
    }

    void handle(MatchEventAppended e) {
        try {
            Match m = matches.findById(e.matchId()).orElse(null);
            if (m == null || m.getOversPerInnings() == null || m.getOversPerInnings() != 20) return;
            LiveScore s = e.score();
            String[] ov = s.overs().split("\\.");
            int legalBalls = Integer.parseInt(ov[0]) * 6 + Integer.parseInt(ov[1]);
            MlClient.WinProbability p = ml.winProbability(s.innings(), s.runs(), s.wickets(), legalBalls,
                    s.innings() == 2 ? s.target() : null);
            long homeId = m.getHomeTeam().getId();
            double home = s.battingTeamId() == homeId ? p.battingTeamWinProbability() : 1 - p.battingTeamWinProbability();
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
        } catch (Exception ex) {
            log.warn("Win probability for match {} seq {} failed: {}", e.matchId(), e.sequence(), ex.getMessage());
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
