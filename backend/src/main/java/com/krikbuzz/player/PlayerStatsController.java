package com.krikbuzz.player;

import com.krikbuzz.ml.MlClient;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@Validated
public class PlayerStatsController {

    private final PlayerStatsService stats;
    private final MlClient ml;

    public PlayerStatsController(PlayerStatsService stats, MlClient ml) {
        this.stats = stats;
        this.ml = ml;
    }

    @GetMapping("/api/v1/players/{id}/stats")
    public PlayerStatsService.PlayerStats stats(@PathVariable long id) {
        return stats.stats(id);
    }

    public record ProjectionView(boolean available, String note, MlClient.Projection batting, MlClient.Projection bowling) {
    }

    /** Next-innings expectation from the ML player-performance model, fed with this player's stored history. */
    @GetMapping("/api/v1/players/{id}/projection")
    public ProjectionView projection(@PathVariable long id,
                                     @RequestParam(defaultValue = "4") @Min(1) @Max(11) int battingPosition) {
        // 404 for unknown players
        if (!stats.stats(id).careers().isEmpty()) {
            return new ProjectionView(false, "Projections need innings-by-innings history, which is kept for demo players only", null, null);
        }
        if (!ml.isEnabled()) return new ProjectionView(false, "ML service is not configured", null, null);
        List<Map<String, Object>> bat = stats.battingHistory(id).stream()
                .map(b -> Map.<String, Object>of("runs", b.runs(), "balls", Math.min(b.balls(), 200), "out", b.out())).toList();
        List<Map<String, Object>> bowl = stats.bowlingHistory(id).stream()
                .map(b -> Map.<String, Object>of("balls", Math.min(b.balls(), 60), "runs", Math.min(b.runs(), 150),
                        "wickets", b.wickets())).toList();
        bat = bat.subList(Math.max(0, bat.size() - 500), bat.size()); // ML service accepts at most 500
        bowl = bowl.subList(Math.max(0, bowl.size() - 500), bowl.size());
        try {
            return new ProjectionView(true, "Rough expectation from the player's own history; single-game outcomes vary widely",
                    ml.batterProjection(battingPosition, bat), ml.bowlerProjection(bowl));
        } catch (MlClient.MlUnavailableException e) {
            return new ProjectionView(false, e.getMessage(), null, null);
        }
    }
}
