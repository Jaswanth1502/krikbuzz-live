package com.krikbuzz.simulator;

import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/**
 * Runs live simulations on a scheduler. At most one task per match: the registry uses atomic
 * {@code compute}, so repeated start/resume calls never create a second task.
 */
@Component
public class SimulatorRunner {

    private static final Logger log = LoggerFactory.getLogger(SimulatorRunner.class);

    private final SimulatorService service;
    private final MatchRepository matches;
    private final ThreadPoolTaskScheduler scheduler;
    private final boolean resumeOnStartup;
    private final Map<Long, ScheduledFuture<?>> tasks = new ConcurrentHashMap<>();

    public SimulatorRunner(SimulatorService service, MatchRepository matches,
                           @Value("${krikbuzz.simulator.resume-on-startup:true}") boolean resumeOnStartup,
                           @Value("${krikbuzz.simulator.threads:4}") int threads) {
        this.service = service;
        this.matches = matches;
        this.resumeOnStartup = resumeOnStartup;
        this.scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(threads);
        scheduler.setThreadNamePrefix("simulator-");
        scheduler.initialize();
    }

    /** Returns true if a new task was scheduled, false if one was already running. */
    public boolean ensureRunning(long matchId) {
        int interval = service.config(matchId).getBallIntervalMs();
        boolean[] created = {false};
        tasks.compute(matchId, (id, existing) -> {
            if (existing != null && !existing.isDone()) return existing;
            created[0] = true;
            return scheduler.scheduleWithFixedDelay(() -> tick(id), Duration.ofMillis(interval));
        });
        return created[0];
    }

    public void stop(long matchId) {
        ScheduledFuture<?> f = tasks.remove(matchId);
        if (f != null) f.cancel(false);
    }

    public boolean isRunning(long matchId) {
        ScheduledFuture<?> f = tasks.get(matchId);
        return f != null && !f.isDone();
    }

    int activeTasks() {
        return (int) tasks.values().stream().filter(f -> !f.isDone()).count();
    }

    private void tick(long matchId) {
        try {
            MatchStatus status = matches.findById(matchId).map(m -> m.getStatus()).orElse(MatchStatus.ABANDONED);
            if (status != MatchStatus.LIVE) {
                stop(matchId);
                return;
            }
            if (service.step(matchId, 1).completed()) stop(matchId);
        } catch (OptimisticLockingFailureException e) {
            log.debug("Simulator tick for match {} raced with a status change; retrying next tick", matchId);
        } catch (RuntimeException e) {
            log.error("Simulator for match {} failed; pausing it", matchId, e);
            stop(matchId);
            try {
                service.pause(matchId);
            } catch (RuntimeException ignored) {
                // already not LIVE
            }
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    void resumeAfterRestart() {
        if (!resumeOnStartup) return;
        List<Long> live = matches.findByStatusIn(List.of(MatchStatus.LIVE)).stream()
                .filter(m -> m.getSource() == MatchSource.SIMULATED).map(m -> m.getId()).toList();
        live.forEach(this::ensureRunning);
        if (!live.isEmpty()) log.info("Resumed {} simulated matches after restart", live.size());
    }

    @PreDestroy
    void shutdown() {
        scheduler.shutdown();
    }
}
