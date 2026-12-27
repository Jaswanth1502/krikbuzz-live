package com.krikbuzz.prediction;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class PredictionDtos {

    private PredictionDtos() {
    }

    public record PredictionRequest(@NotBlank @Size(max = 100) String value) {
    }

    public record PredictionResponse(Long id, Long matchId, PredictionType type, String value, PredictionStatus status,
                                     int pointsAwarded, Instant lockedAt, Instant settledAt, Instant createdAt) {
        public static PredictionResponse from(Prediction p) {
            return new PredictionResponse(p.getId(), p.getMatch().getId(), p.getPredictionType(), p.getPredictedValue(),
                    p.getStatus(), p.getPointsAwarded(), p.getLockedAt(), p.getSettledAt(), p.getCreatedAt());
        }
    }

    /** One row of a fan's own history, with names instead of ids. */
    public record PredictionHistoryItem(Long id, Long matchId, String homeTeam, String awayTeam, PredictionType type,
                                        String value, String valueLabel, PredictionStatus status, int pointsAwarded,
                                        Instant createdAt) {
    }

    public record VoteShare(String value, long votes) {
    }

    public record CrowdSummary(Long matchId, boolean open, List<VoteShare> matchWinner) {
    }
}
