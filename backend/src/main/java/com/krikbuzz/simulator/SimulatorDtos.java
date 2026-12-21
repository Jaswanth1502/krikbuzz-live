package com.krikbuzz.simulator;

import com.krikbuzz.match.MatchFormat;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class SimulatorDtos {

    private SimulatorDtos() {
    }

    /**
     * @param homeXi optional ordered batting order of 11 player ids; defaults to the team's first 11 players by name
     * @param seed   optional; the same seed and XIs replay the same match
     */
    public record CreateSimulationRequest(
            @NotNull Long homeTeamId,
            @NotNull Long awayTeamId,
            @NotNull MatchFormat format,
            @Min(1) @Max(50) Integer oversPerInnings,
            @Size(max = 200) String venue,
            @Size(min = 11, max = 11) List<Long> homeXi,
            @Size(min = 11, max = 11) List<Long> awayXi,
            Long seed,
            @Min(50) @Max(60000) Integer ballIntervalMs) {
    }

    public record SimulationStatus(long matchId, String status, long lastSequence, String phase, long seed,
                                   int ballIntervalMs, boolean runnerActive) {
    }

    public record StepResult(long matchId, int applied, long lastSequence, String phase, boolean completed) {
    }

    public record DemoTeamsResponse(long homeTeamId, long awayTeamId) {
    }
}
