package com.krikbuzz.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.krikbuzz.match.MatchEventType;
import com.krikbuzz.scoring.LiveScore;

/**
 * What subscribers of {@code /topic/matches/{id}} receive. {@code sequence} lets clients detect gaps and
 * fetch {@code /api/v1/matches/{id}/events?afterSeq=} after a reconnect.
 */
public record LiveMessage(long matchId, long sequence, MatchEventType type, JsonNode payload, LiveScore score) {
}
