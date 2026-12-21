package com.krikbuzz.ai;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.user.User;
import jakarta.persistence.EntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Ask the Match, innings summaries and insights. Every output is persisted with the model name. */
@Service
public class AiService {

    private final GeminiClient gemini;
    private final GeminiProperties props;
    private final MatchContextBuilder contexts;
    private final MatchService matches;
    private final MatchEventStore store;
    private final AIConversationRepository conversations;
    private final AICommentaryRepository commentary;
    private final EntityManager em;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final ConcurrentHashMap<Long, Deque<Long>> askWindows = new ConcurrentHashMap<>();

    public AiService(GeminiClient gemini, GeminiProperties props, MatchContextBuilder contexts, MatchService matches,
                     MatchEventStore store, AIConversationRepository conversations, AICommentaryRepository commentary,
                     EntityManager em, Clock clock, PlatformTransactionManager txManager) {
        this.gemini = gemini;
        this.props = props;
        this.contexts = contexts;
        this.matches = matches;
        this.store = store;
        this.conversations = conversations;
        this.commentary = commentary;
        this.em = em;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    public record Answer(String answer, String model, long contextSequence, boolean simulated) {
    }

    public record CommentaryView(Long id, CommentaryType type, String content, Long eventSequence, Short inningsNumber,
                                 String model, java.time.Instant createdAt) {
        static CommentaryView from(AICommentary c) {
            return new CommentaryView(c.getId(), c.getCommentaryType(), c.getContent(), c.getEventSequence(),
                    c.getInningsNumber(), c.getModel(), c.getCreatedAt());
        }
    }

    public record Status(boolean configured, String model, boolean commentaryEnabled, boolean moderationEnabled) {
    }

    public Status status() {
        return new Status(props.isConfigured(), props.model(), props.commentaryEnabled() && props.isConfigured(),
                props.moderationEnabled() && props.isConfigured());
    }

    public Answer ask(long userId, long matchId, String question) {
        requireConfigured();
        rateLimit(userId);
        Match m = matches.require(matchId);
        MatchContextBuilder.Context ctx = contexts.build(matchId);
        String prompt = "MATCH CONTEXT:\n" + ctx.text() + "\nFAN QUESTION:\n" + question.strip();
        GeminiClient.Result r = gemini.generate(Prompts.ASK, prompt, 400, false);
        saveConversation(userId, matchId, question.strip(), r, ctx.sequence());
        return new Answer(r.text(), r.modelVersion(), ctx.sequence(), m.getSource() == MatchSource.SIMULATED);
    }

    private void saveConversation(long userId, long matchId, String question, GeminiClient.Result r, long seq) {
        tx.executeWithoutResult(st -> {
        AIConversation c = new AIConversation();
        c.setUser(em.getReference(User.class, userId));
        c.setMatch(em.getReference(Match.class, matchId));
        c.setQuestion(question);
        c.setAnswer(r.text());
        c.setModel(r.modelVersion());
        c.setContextSequence(seq);
        conversations.save(c);
        });
    }

    /** Returns the stored summary, generating it once when the innings is complete. */
    public CommentaryView inningsSummary(long matchId, int inningsNumber, boolean mayGenerate) {
        var existing = commentary.findByMatchIdAndCommentaryTypeAndInningsNumber(matchId, CommentaryType.INNINGS_SUMMARY,
                (short) inningsNumber);
        if (existing.isPresent()) return CommentaryView.from(existing.get());
        MatchScoreState s = store.currentState(matchId);
        if (s == null || s.innings.size() < inningsNumber || !s.innings.get(inningsNumber - 1).completed) {
            throw new com.krikbuzz.common.ConflictException("Innings " + inningsNumber + " is not complete yet");
        }
        if (!mayGenerate) throw new com.krikbuzz.common.ResourceNotFoundException("Innings summary", inningsNumber);
        requireConfigured();
        MatchContextBuilder.Context ctx = contexts.build(matchId);
        GeminiClient.Result r = gemini.generate(Prompts.INNINGS_SUMMARY,
                "MATCH CONTEXT:\n" + ctx.text() + "\nTASK: Summarise innings " + inningsNumber + ".", 400, false);
        try {
            return CommentaryView.from(saveCommentary(matchId, CommentaryType.INNINGS_SUMMARY, r, ctx.sequence(),
                    (short) inningsNumber));
        } catch (DataIntegrityViolationException race) {
            return CommentaryView.from(commentary.findByMatchIdAndCommentaryTypeAndInningsNumber(matchId,
                    CommentaryType.INNINGS_SUMMARY, (short) inningsNumber).orElseThrow());
        }
    }

    /** Reuses the latest insight unless at least 12 events have happened since. */
    public CommentaryView insights(long userId, long matchId) {
        requireConfigured();
        matches.require(matchId);
        long seq = store.lastSequence(matchId);
        var latest = commentary.findFirstByMatchIdAndCommentaryTypeOrderByIdDesc(matchId, CommentaryType.INSIGHT);
        if (latest.isPresent() && latest.get().getEventSequence() != null && seq - latest.get().getEventSequence() < 12) {
            return CommentaryView.from(latest.get());
        }
        rateLimit(userId);
        MatchContextBuilder.Context ctx = contexts.build(matchId);
        GeminiClient.Result r = gemini.generate(Prompts.INSIGHTS, "MATCH CONTEXT:\n" + ctx.text(), 400, false);
        return CommentaryView.from(saveCommentary(matchId, CommentaryType.INSIGHT, r, ctx.sequence(), null));
    }

    public List<CommentaryView> recentCommentary(long matchId, int limit) {
        return commentary.findByMatchIdAndCommentaryTypeInOrderByIdDesc(matchId,
                        EnumSet.of(CommentaryType.BALL, CommentaryType.OVER, CommentaryType.INNINGS_SUMMARY),
                        PageRequest.of(0, limit))
                .stream().map(CommentaryView::from).toList();
    }

    AICommentary saveCommentary(long matchId, CommentaryType type, GeminiClient.Result r, Long seq, Short innings) {
        return tx.execute(st -> {
        AICommentary c = new AICommentary();
        c.setMatch(em.getReference(Match.class, matchId));
        c.setCommentaryType(type);
        c.setContent(r.text());
        c.setModel(r.modelVersion());
        c.setEventSequence(seq);
        c.setInningsNumber(innings);
        return commentary.saveAndFlush(c);
        });
    }

    private void requireConfigured() {
        if (!props.isConfigured()) {
            throw new AiException(AiException.Kind.NOT_CONFIGURED, "AI features are not configured (GEMINI_API_KEY)");
        }
    }

    private void rateLimit(long userId) {
        long now = clock.millis();
        Deque<Long> q = askWindows.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() >= 60_000) q.pollFirst();
            if (q.size() >= props.askPerUserPerMinute()) {
                throw new AiException(AiException.Kind.USER_LIMIT, "Too many AI requests; try again in a minute");
            }
            q.addLast(now);
        }
    }
}
