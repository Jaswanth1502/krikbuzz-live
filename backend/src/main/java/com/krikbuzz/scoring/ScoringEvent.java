package com.krikbuzz.scoring;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.krikbuzz.delivery.ExtrasType;
import com.krikbuzz.delivery.WicketType;
import com.krikbuzz.match.TossDecision;

import java.util.List;

/**
 * Inputs to the scoring engine. Both the simulator and (later) ball-by-ball providers produce these;
 * the engine alone decides what they mean. Serialized as the payload of a MatchEvent.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ScoringEvent.MatchStarted.class, name = "MATCH_STARTED"),
        @JsonSubTypes.Type(value = ScoringEvent.InningsStarted.class, name = "INNINGS_STARTED"),
        @JsonSubTypes.Type(value = ScoringEvent.Delivery.class, name = "DELIVERY"),
        @JsonSubTypes.Type(value = ScoringEvent.BatterIn.class, name = "BATTER_IN")
})
public sealed interface ScoringEvent {

    /** Toss and playing XIs. Squads are ordered batting orders. */
    record MatchStarted(long tossWinnerTeamId, TossDecision tossDecision,
                        long homeTeamId, List<Long> homeXi, long awayTeamId, List<Long> awayXi) implements ScoringEvent {
    }

    record InningsStarted(long battingTeamId, long strikerId, long nonStrikerId) implements ScoringEvent {
    }

    /**
     * One ball as bowled.
     *
     * @param batRuns   runs credited to the striker (0–6)
     * @param extrasType null for a fair delivery with no extras
     * @param extraRuns runs scored as extras <em>excluding</em> the automatic 1-run wide/no-ball penalty
     *                  (byes, leg byes, runs taken off a wide, byes off a no-ball)
     * @param dismissedId null unless {@code wicketType} is set
     */
    record Delivery(long bowlerId, long strikerId, long nonStrikerId, int batRuns, ExtrasType extrasType,
                    int extraRuns, WicketType wicketType, Long dismissedId) implements ScoringEvent {
    }

    /** Next batter walks in to fill the vacant end after a wicket. */
    record BatterIn(long batterId) implements ScoringEvent {
    }
}
