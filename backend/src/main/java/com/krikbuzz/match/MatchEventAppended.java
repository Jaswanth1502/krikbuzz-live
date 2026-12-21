package com.krikbuzz.match;

/** Published inside the appending transaction; listeners that broadcast must use AFTER_COMMIT. */
public record MatchEventAppended(long matchId, long sequence, MatchEventType type, String payload) {
}
