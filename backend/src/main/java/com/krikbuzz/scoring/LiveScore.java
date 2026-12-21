package com.krikbuzz.scoring;

/** Compact score line sent with every live message so clients can render without a full state fetch. */
public record LiveScore(String phase, Integer innings, Long battingTeamId, Integer runs, Integer wickets,
                        String overs, Integer target, Long strikerId, Long nonStrikerId, Long bowlerId,
                        boolean freeHit, String result, String providerStatus) {

    public static LiveScore of(MatchScoreState s) {
        if (s == null) return null;
        MatchScoreState.Innings in = s.current();
        String result = s.result == null ? null : s.result.text();
        String providerStatus = s.snapshot == null ? null : s.snapshot.statusText();
        if (in == null) {
            return new LiveScore(s.phase.name(), null, null, null, null, null, null, null, null, null, false, result,
                    providerStatus);
        }
        return new LiveScore(s.phase.name(), in.number, in.battingTeamId, in.runs, in.wickets, in.oversText(),
                in.target, in.strikerId, in.nonStrikerId, in.currentBowlerId, in.freeHitNext, result, providerStatus);
    }
}
