package com.krikbuzz.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.MatchEventAppended;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Broadcasts match events only after their transaction commits (persist before broadcast). */
@Component
public class MatchBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(MatchBroadcaster.class);

    private final LiveRelay relay;
    private final ObjectMapper mapper;

    public MatchBroadcaster(LiveRelay relay, ObjectMapper mapper) {
        this.relay = relay;
        this.mapper = mapper;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommitted(MatchEventAppended e) {
        try {
            JsonNode payload = mapper.readTree(e.payload());
            relay.publish(new LiveMessage(e.matchId(), e.sequence(), e.type(), payload, e.score()));
        } catch (Exception ex) {
            // The event is already stored; clients recover it through replay. Never fail the committed work.
            log.warn("Broadcast of match {} seq {} failed: {}", e.matchId(), e.sequence(), ex.getMessage());
        }
    }
}
