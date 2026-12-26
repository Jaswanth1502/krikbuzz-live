package com.krikbuzz.match;

import com.krikbuzz.team.TeamDtos.TeamResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class MatchDtos {

    private MatchDtos() {
    }

    public record MatchRequest(
            @NotNull Long homeTeamId,
            @NotNull Long awayTeamId,
            @NotNull MatchFormat format,
            @Min(1) @Max(50) Integer oversPerInnings,
            @Size(max = 200) String venue,
            Instant scheduledStart,
            Long tournamentId) {
    }

    public record TournamentSummary(Long id, String name) {
    }

    public record ScoreSummary(String label, Long teamId, int runs, int wickets, String overs) {
    }

    public record CategoryMatchesResponse(MatchCategory category, long total, List<MatchResponse> matches) {
    }

    public record MatchResponse(Long id, MatchSource source, String externalId, TournamentSummary tournament,
                                TeamResponse homeTeam, TeamResponse awayTeam, MatchFormat format,
                                Integer oversPerInnings, String venue, Instant scheduledStart, MatchStatus status,
                                MatchCategory category, Long tossWinnerTeamId, TossDecision tossDecision,
                                Long winnerTeamId, String resultText, String statusText, List<ScoreSummary> scores,
                                Instant lastUpdatedAt, Long scoreDelayThresholdMs, Instant createdAt) {

        public static MatchResponse from(Match m) {
            return from(m, null, List.of(), null, null);
        }

        public static MatchResponse from(Match m, String statusText, List<ScoreSummary> scores) {
            return from(m, statusText, scores, null, null);
        }

        public static MatchResponse from(Match m, String statusText, List<ScoreSummary> scores, Instant lastUpdatedAt) {
            return from(m, statusText, scores, lastUpdatedAt, null);
        }

        public static MatchResponse from(Match m, String statusText, List<ScoreSummary> scores,
                                         Instant lastUpdatedAt, Long scoreDelayThresholdMs) {
            return new MatchResponse(m.getId(), m.getSource(), m.getExternalId(),
                    m.getTournament() == null ? null
                            : new TournamentSummary(m.getTournament().getId(), m.getTournament().getName()),
                    TeamResponse.from(m.getHomeTeam()), TeamResponse.from(m.getAwayTeam()), m.getFormat(),
                    m.getOversPerInnings(), m.getVenue(), m.getScheduledStart(), m.getStatus(),
                    m.getCategory() == null ? MatchCategory.OTHER : m.getCategory(),
                    m.getTossWinner() == null ? null : m.getTossWinner().getId(), m.getTossDecision(),
                    m.getWinner() == null ? null : m.getWinner().getId(), m.getResultText(),
                    statusText, scores == null ? List.of() : scores, lastUpdatedAt, scoreDelayThresholdMs,
                    m.getCreatedAt());
        }
    }
}
