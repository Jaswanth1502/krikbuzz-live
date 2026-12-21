package com.krikbuzz.match;

import com.krikbuzz.scoring.LiveScore;

/**
 * Published inside the appending transaction. Broadcasting listeners must use AFTER_COMMIT so that clients never
 * see an event that was rolled back ("persist before broadcast").
 */
public record MatchEventAppended(long matchId, long sequence, MatchEventType type, String payload, LiveScore score) {
}
