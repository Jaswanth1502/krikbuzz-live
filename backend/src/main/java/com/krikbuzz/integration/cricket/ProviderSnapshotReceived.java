package com.krikbuzz.integration.cricket;

/** Raised after a provider snapshot is mapped to a match. The Stage 7 event pipeline turns it into MatchEvents. */
public record ProviderSnapshotReceived(Long matchId, ProviderMatch snapshot) {
}
