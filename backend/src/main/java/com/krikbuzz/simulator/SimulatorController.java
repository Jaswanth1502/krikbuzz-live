package com.krikbuzz.simulator;

import com.krikbuzz.match.MatchDtos.MatchResponse;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorDtos.DemoTeamsResponse;
import com.krikbuzz.simulator.SimulatorDtos.SimulationStatus;
import com.krikbuzz.simulator.SimulatorDtos.StepResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Demo simulator management (ADMIN, via /api/v1/admin/**). */
@RestController
@Validated
@RequestMapping("/api/v1/admin/simulator")
public class SimulatorController {

    private final SimulatorService service;
    private final SimulatorRunner runner;
    private final MatchService matchService;
    private final MatchEventStore store;

    public SimulatorController(SimulatorService service, SimulatorRunner runner, MatchService matchService,
                               MatchEventStore store) {
        this.service = service;
        this.runner = runner;
        this.matchService = matchService;
        this.store = store;
    }

    @PostMapping("/demo-teams")
    @ResponseStatus(HttpStatus.CREATED)
    public DemoTeamsResponse demoTeams() {
        return service.createDemoTeams();
    }

    @PostMapping("/matches")
    @ResponseStatus(HttpStatus.CREATED)
    public MatchResponse create(@Valid @RequestBody CreateSimulationRequest req) {
        return matchService.get(service.create(req));
    }

    @GetMapping("/matches/{id}")
    public SimulationStatus status(@PathVariable long id) {
        var match = service.requireSimulated(id);
        var cfg = service.config(id);
        MatchScoreState s = store.currentState(id);
        return new SimulationStatus(id, match.getStatus().name(), store.lastSequence(id),
                s == null ? null : s.phase.name(), cfg.getSeed(), cfg.getBallIntervalMs(), runner.isRunning(id));
    }

    @PostMapping("/matches/{id}/start")
    public SimulationStatus start(@PathVariable long id) {
        service.start(id);
        runner.ensureRunning(id);
        return status(id);
    }

    @PostMapping("/matches/{id}/pause")
    public SimulationStatus pause(@PathVariable long id) {
        service.pause(id);
        runner.stop(id);
        return status(id);
    }

    @PostMapping("/matches/{id}/resume")
    public SimulationStatus resume(@PathVariable long id) {
        service.resume(id);
        runner.ensureRunning(id);
        return status(id);
    }

    /** Manually advance a PAUSED (or LIVE) simulation by up to {@code count} events. */
    @PostMapping("/matches/{id}/step")
    public StepResult step(@PathVariable long id, @RequestParam(defaultValue = "1") @Min(1) @Max(2000) int count) {
        return service.step(id, count);
    }
}
