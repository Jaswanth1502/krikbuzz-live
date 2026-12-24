package com.krikbuzz.integration.cricket;

import com.krikbuzz.match.MatchFormat;

import java.time.Instant;
import java.util.List;

/**
 * Provider-neutral snapshot of a real match. Adapters normalize provider payloads into this shape;
 * nothing here is ever produced by the simulator.
 *
 * @param started null when the provider did not say
 * @param ended   null when the provider did not say
 * @param tossWinner team name as the provider wrote it (case may differ from {@code teams}); null if not given
 * @param tossChoice provider value such as "bat" or "bowl"; null if not given
 * @param matchWinner team name as the provider wrote it; null if not given
 */
public record ProviderMatch(String provider, String externalId, String name, MatchFormat format, String statusText,
                            String venue, Instant startTime, List<String> teams, List<InningsScore> scores,
                            Boolean started, Boolean ended, String tossWinner, String tossChoice, String matchWinner,
                            String seriesId, String seriesName, List<TeamInfo> teamInfo) {

    /** For callers that don't carry series/teamInfo metadata. */
    public ProviderMatch(String provider, String externalId, String name, MatchFormat format, String statusText,
                         String venue, Instant startTime, List<String> teams, List<InningsScore> scores,
                         Boolean started, Boolean ended, String tossWinner, String tossChoice, String matchWinner) {
        this(provider, externalId, name, format, statusText, venue, startTime, teams, scores, started, ended,
                tossWinner, tossChoice, matchWinner, null, null, List.of());
    }

    /** For payloads without toss or winner fields (e.g. CricketData currentMatches). */
    public ProviderMatch(String provider, String externalId, String name, MatchFormat format, String statusText,
                         String venue, Instant startTime, List<String> teams, List<InningsScore> scores,
                         Boolean started, Boolean ended) {
        this(provider, externalId, name, format, statusText, venue, startTime, teams, scores, started, ended,
                null, null, null, null, null, List.of());
    }

    /** Optional team metadata provided by CricketData's teamInfo array. */
    public record TeamInfo(String name, String shortName, String logoUrl) {
    }

    /** One innings line, e.g. "India Inning 1": 187/6 in 19.4 overs. */
    public record InningsScore(String inning, int runs, int wickets, String overs) {

        /** Converts cricket overs notation ("19.4" = 19 overs and 4 balls) to legal balls. */
        public int legalBalls() {
            if (overs == null || overs.isBlank()) return 0;
            String[] parts = overs.trim().split("\\.");
            int whole = Integer.parseInt(parts[0]);
            int balls = parts.length > 1 && !parts[1].isEmpty() ? Integer.parseInt(parts[1]) : 0;
            if (balls > 5) throw new IllegalArgumentException("Invalid overs value " + overs);
            return whole * 6 + balls;
        }
    }
}
