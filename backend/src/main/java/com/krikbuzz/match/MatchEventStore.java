package com.krikbuzz.match;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoringEngine;
import com.krikbuzz.scoring.ScoringEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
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
    private final Clock clock;

    public MatchEventStore(MatchStateRepository states, MatchEventRepository events, ObjectMapper mapper,
                           ApplicationEventPublisher publisher, Clock clock) {
        this.states = states;
        this.events = events;
        this.mapper = mapper;
        this.publisher = publisher;
        this.clock = clock;
    }

    public record Appended(long sequence, MatchScoreState state) {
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

    @Transactional(readOnly = true)
    public long lastSequence(long matchId) {
        return states.findById(matchId).map(MatchState::getLastSequence).orElse(0L);
    }

    /** Validates and applies a scoring event. A {@link com.krikbuzz.scoring.ScoringException} rolls everything back. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Appended appendScoring(Match match, MatchSource source, ScoringEvent event, String externalEventId) {
        MatchState row = lock(match.getId());
        MatchScoreState state = ScoringEngine.apply(read(row.getState()), event);
        long seq = store(match, row, source, typeOf(event), write(event), externalEventId);
        row.setState(write(state));
        return new Appended(seq, state);
    }

    /** Non-scoring events (pause, resume, completion, snapshots). */
    @Transactional(propagation = Propagation.MANDATORY)
    public long appendControl(Match match, MatchSource source, MatchEventType type, Map<String, ?> payload) {
        MatchState row = lock(match.getId());
        return store(match, row, source, type, write(payload), null);
    }

    private long store(Match match, MatchState row, MatchSource source, MatchEventType type, String payload,
                       String externalEventId) {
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
        publisher.publishEvent(new MatchEventAppended(match.getId(), seq, type, payload));
        return seq;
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
