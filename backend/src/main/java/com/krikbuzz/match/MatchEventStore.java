package com.krikbuzz.match;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.scoring.LiveScore;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoringEngine;
import com.krikbuzz.scoring.ScoreSnapshot;
import com.krikbuzz.scoring.ScoringEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Append-only event log + materialized state for a match. Every append runs under a row lock on
 * {@code match_states}, assigns the next sequence number, validates through the scoring engine and stores the
 * event and the new state in the same transaction. Nothing is broadcast before commit.
 */
@Service
public class MatchEventStore {

    private final MatchStateRepository states;
    private final MatchEventRepository events;
    private final ObjectMapper mapper;
    private final ApplicationEventPublisher publisher;
    private final MatchProjector projector;
    private final Clock clock;

    public MatchEventStore(MatchStateRepository states, MatchEventRepository events, ObjectMapper mapper,
                           ApplicationEventPublisher publisher, MatchProjector projector, Clock clock) {
        this.states = states;
        this.events = events;
        this.mapper = mapper;
        this.publisher = publisher;
        this.projector = projector;
        this.clock = clock;
    }

    /** {@code duplicate} is true when the external event id was already stored; nothing changed then. */
    public record Appended(long sequence, MatchScoreState state, boolean duplicate) {
    }

    /** Creates the empty state row for a match (idempotent). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void initialize(Match match) {
        if (!states.existsById(match.getId())) {
            states.saveAndFlush(new MatchState(match, write(new MatchScoreState(match.getOversPerInnings()))));
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public MatchScoreState lockState(long matchId) {
        return read(lock(matchId).getState());
    }

    @Transactional(readOnly = true)
    public MatchScoreState currentState(long matchId) {
        return states.findById(matchId).map(s -> read(s.getState())).orElse(null);
    }

    /** Every stored provider score of a match up to and including {@code maxSequence}, oldest first. */
    @Transactional(readOnly = true)
    public List<ScoreSnapshot> snapshots(long matchId, long maxSequence) {
        return events.findByMatchIdAndEventTypeOrderBySequenceAsc(matchId, MatchEventType.SCORE_SNAPSHOT).stream()
                .filter(e -> e.getSequence() <= maxSequence)
                .map(e -> readSnapshot(e.getPayload())).toList();
    }

    private ScoreSnapshot readSnapshot(String json) {
        try {
            return mapper.readValue(json, ScoreSnapshot.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt score snapshot", e);
        }
    }

    @Transactional(readOnly = true)
    public long lastSequence(long matchId) {
        return states.findById(matchId).map(MatchState::getLastSequence).orElse(0L);
    }

    /**
     * Validates and applies a scoring event, then updates the innings/delivery projections. Events carrying an
     * external id already stored for this match and source are ignored (provider re-deliveries).
     * A {@link com.krikbuzz.scoring.ScoringException} rolls everything back.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Appended appendScoring(Match match, MatchSource source, ScoringEvent event, String externalEventId) {
        MatchState row = lock(match.getId());
        MatchScoreState state = read(row.getState());
        if (isDuplicate(match, source, externalEventId)) return new Appended(row.getLastSequence(), state, true);
        MatchProjector.BallPosition pos = MatchProjector.BallPosition.before(state);
        ScoringEngine.apply(state, event);
        MatchEvent stored = store(match, row, state, source, typeOf(event), write(event), externalEventId);
        row.setState(write(state));
        projector.project(match, stored, event, state, pos);
        return new Appended(stored.getSequence(), state, false);
    }

    /**
     * Records a provider score snapshot. {@code externalEventId} should identify the snapshot content so that
     * an unchanged score polled again is not stored twice.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Appended appendSnapshot(Match match, MatchSource source, ScoreSnapshot snapshot, String externalEventId) {
        initialize(match);
        MatchState row = lock(match.getId());
        MatchScoreState state = read(row.getState());
        if (snapshot != null && snapshot.capturedAt() != null) {
            state.lastCheckedAt = snapshot.capturedAt();
        }
        if (isDuplicate(match, source, externalEventId)) {
            row.setState(write(state));
            return new Appended(row.getLastSequence(), state, true);
        }
        state.snapshot = snapshot;
        MatchEvent stored = store(match, row, state, source, MatchEventType.SCORE_SNAPSHOT, write(snapshot), externalEventId);
        row.setState(write(state));
        return new Appended(stored.getSequence(), state, false);
    }

    /** Records that a successful provider check included this match without creating a score event. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void touchLastChecked(Match match, Instant checkedAt) {
        initialize(match);
        MatchState row = lock(match.getId());
        MatchScoreState state = read(row.getState());
        state.lastCheckedAt = checkedAt;
        row.setState(write(state));
    }

    private boolean isDuplicate(Match match, MatchSource source, String externalEventId) {
        return externalEventId != null
                && events.existsByMatchIdAndSourceAndExternalEventId(match.getId(), source, externalEventId);
    }

    /** Non-scoring events (pause, resume, completion, snapshots). */
    @Transactional(propagation = Propagation.MANDATORY)
    public long appendControl(Match match, MatchSource source, MatchEventType type, Map<String, ?> payload) {
        MatchState row = lock(match.getId());
        return store(match, row, read(row.getState()), source, type, write(payload), null).getSequence();
    }

    private MatchEvent store(Match match, MatchState row, MatchScoreState state, MatchSource source,
                             MatchEventType type, String payload, String externalEventId) {
        long seq = row.getLastSequence() + 1;
        MatchEvent e = new MatchEvent();
        e.setMatch(match);
        e.setSequence(seq);
        e.setEventType(type);
        e.setSource(source);
        e.setExternalEventId(externalEventId);
        e.setPayload(payload);
        e.setOccurredAt(clock.instant());
        events.save(e);
        row.setLastSequence(seq);
        publisher.publishEvent(new MatchEventAppended(match.getId(), seq, type, payload, LiveScore.of(state)));
        return e;
    }

    private MatchState lock(long matchId) {
        return states.findForUpdate(matchId)
                .orElseThrow(() -> new IllegalStateException("Match " + matchId + " has no state row"));
    }

    static MatchEventType typeOf(ScoringEvent e) {
        return switch (e) {
            case ScoringEvent.MatchStarted m -> MatchEventType.MATCH_STARTED;
            case ScoringEvent.InningsStarted i -> MatchEventType.INNINGS_STARTED;
            case ScoringEvent.Delivery d -> MatchEventType.DELIVERY;
            case ScoringEvent.BatterIn b -> MatchEventType.BATTER_IN;
        };
    }

    private String write(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private MatchScoreState read(String json) {
        try {
            return mapper.readValue(json, MatchScoreState.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt match state", e);
        }
    }
}
