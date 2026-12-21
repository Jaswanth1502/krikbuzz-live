package com.krikbuzz.match;

/** Domain events published inside the transaction that changes a match's status. */
public final class MatchLifecycle {

    private MatchLifecycle() {
    }

    /** Play has begun: fan predictions must lock. */
    public record WentLive(long matchId) {
    }

    /** Result is final: predictions can be settled. */
    public record Completed(long matchId) {
    }
}
