package com.krikbuzz.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.MatchEventAppended;
import com.krikbuzz.match.MatchEventType;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Generates AI commentary for key moments (wickets, boundaries, end of an over) after the event commits.
 * Runs on one background thread with a small queue: when Gemini is slow, moments are skipped rather than
 * delaying the live score. Output goes to {@code /topic/matches/{id}/ai}.
 */
@Component
public class AiCommentaryListener {

    private static final Logger log = LoggerFactory.getLogger(AiCommentaryListener.class);

    private final GeminiProperties props;
    private final GeminiClient gemini;
    private final MatchContextBuilder contexts;
    private final AiService ai;
    private final AICommentaryRepository repo;
    private final SimpMessagingTemplate messaging;
    private final ObjectMapper mapper;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), r -> {
        Thread t = new Thread(r, "ai-commentary");
        t.setDaemon(true);
        return t;
    });

    public AiCommentaryListener(GeminiProperties props, GeminiClient gemini, MatchContextBuilder contexts, AiService ai,
                                AICommentaryRepository repo, SimpMessagingTemplate messaging, ObjectMapper mapper) {
        this.props = props;
        this.gemini = gemini;
        this.contexts = contexts;
        this.ai = ai;
        this.repo = repo;
        this.messaging = messaging;
        this.mapper = mapper;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommitted(MatchEventAppended e) {
        if (!props.commentaryEnabled() || !props.isConfigured() || e.type() != MatchEventType.DELIVERY) return;
        String moment = moment(e);
        if (moment == null) return;
        try {
            worker.execute(() -> generate(e, moment));
        } catch (RejectedExecutionException full) {
            log.debug("AI commentary queue full; skipping match {} seq {}", e.matchId(), e.sequence());
        }
    }

    /** Returns a short description of why this delivery deserves commentary, or null. */
    String moment(MatchEventAppended e) {
        JsonNode d;
        try {
            d = mapper.readTree(e.payload());
        } catch (Exception ex) {
            return null;
        }
        if (!d.path("wicketType").isNull() && !d.path("wicketType").isMissingNode()) return "wicket";
        int bat = d.path("batRuns").asInt(0);
        if (bat == 4 || bat == 6) return bat == 4 ? "four" : "six";
        String overs = e.score() == null ? null : e.score().overs();
        if (overs != null && overs.endsWith(".0") && !overs.equals("0.0")) return "end of over " + overs.split("\\.")[0];
        return null;
    }

    void generate(MatchEventAppended e, String moment) {
        CommentaryType type = moment.startsWith("end of over") ? CommentaryType.OVER : CommentaryType.BALL;
        try {
            if (repo.existsByMatchIdAndEventSequenceAndCommentaryType(e.matchId(), e.sequence(), type)) return;
            MatchContextBuilder.Context ctx = contexts.build(e.matchId());
            GeminiClient.Result r = gemini.generate(Prompts.COMMENTARY, "MATCH CONTEXT:\n" + ctx.text()
                    + "\nTASK: Commentary for the delivery at event sequence " + e.sequence() + " (" + moment
                    + "). It is the most recent delivery in RECENT DELIVERIES.", 120, false);
            AICommentary saved = ai.saveCommentary(e.matchId(), type, r, e.sequence(), null);
            messaging.convertAndSend("/topic/matches/" + e.matchId() + "/ai", AiService.CommentaryView.from(saved));
        } catch (org.springframework.dao.DataIntegrityViolationException dup) {
            // another instance already wrote it
        } catch (Exception ex) {
            log.warn("AI commentary for match {} seq {} failed: {}", e.matchId(), e.sequence(), ex.getMessage());
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
