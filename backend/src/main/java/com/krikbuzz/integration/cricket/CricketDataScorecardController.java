package com.krikbuzz.integration.cricket;

import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * Serves the saved batting and bowling scorecard of a real CricketData match. Reading never calls CricketData;
 * cards are fetched by {@link ScorecardAutoLoader} or by an admin.
 */
@RestController
@RequestMapping("/api/v1/matches/{matchId}")
public class CricketDataScorecardController {

    private final MatchRepository matches;
    private final ScorecardStore store;

    public CricketDataScorecardController(MatchRepository matches, ScorecardStore store) {
        this.matches = matches;
        this.store = store;
    }

    /** {@code finalCard} is false for a card taken while the match was still going, null for cards saved before it existed. */
    public record ScorecardResponse(
            boolean available,
            String source,
            String statusText,
            String tossWinner,
            String tossChoice,
            String matchWinner,
            Instant updatedAt,
            String note,
            Boolean finalCard,
            List<InningsCard> innings) {
    }

    public record InningsCard(
            String inning,
            Integer runs,
            Integer wickets,
            String overs,
            Integer extras,
            List<BattingRow> batting,
            List<BowlingRow> bowling) {
    }

    public record BattingRow(
            String name,
            String dismissal,
            int runs,
            int balls,
            int fours,
            int sixes,
            double strikeRate,
            boolean notOut) {
    }

    public record BowlingRow(
            String name,
            String overs,
            int maidens,
            int runs,
            int wickets,
            double economy,
            int wides,
            int noBalls) {
    }

    /** Public read: serves saved/cached scorecard ONLY. Never calls CricketData on visitor page loads. */
    @GetMapping("/scorecard")
    public ScorecardResponse scorecard(@PathVariable long matchId) {
        Match match = matches.findWithTeamsById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", matchId));
        if (match.getSource() != MatchSource.CRICKETDATA || match.getExternalId() == null) {
            return new ScorecardResponse(false, match.getSource().name(), null, null, null, null,
                    null, "Full provider scorecard is only for CricketData matches.", null, List.of());
        }
        if (match.getStatus() == MatchStatus.SCHEDULED) {
            return notAvailable("This match has not started yet. The scorecard will appear once play begins.");
        }

        return store.find(match).orElseGet(() -> notAvailable(match.getStatus() == MatchStatus.COMPLETED
                ? "Batting and bowling figures for this match have not been loaded yet."
                : "Batting and bowling figures are added after the match ends."));
    }

    private static ScorecardResponse notAvailable(String note) {
        return new ScorecardResponse(false, "CRICKETDATA", null, null, null, null, null, note, null, List.of());
    }
}
