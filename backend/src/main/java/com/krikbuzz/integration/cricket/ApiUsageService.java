package com.krikbuzz.integration.cricket;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** Persistent per-day request accounting, so restarts never reset the free-plan budget. */
@Service
public class ApiUsageService {

    private final ApiUsageRepository repository;
    private final Clock clock;

    public ApiUsageService(ApiUsageRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Commits on its own so a reservation counts even if the caller later rolls back. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryReserve(String provider, int limit) {
        return tryReserveCost(provider, 1, limit);
    }

    /** Reserves {@code cost} hits atomically (e.g. 10 for match_scorecard). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryReserveCost(String provider, int cost, int limit) {
        if (limit <= 0 || cost <= 0 || cost > limit) return false;
        return repository.tryReserveCost(provider, today(), cost, limit) != null;
    }

    /** Remaining budget for today, taking the higher of our counter and the provider's hitsToday. */
    @Transactional(readOnly = true)
    public int remaining(String provider, int budget) {
        UsageSnapshot s = today(provider);
        int used = Math.max(s.requestsMade(), s.providerHitsToday() != null ? s.providerHitsToday() : 0);
        return Math.max(0, budget - used);
    }

    /** Records the provider's own counters (info.hitsToday / info.hitsLimit) when it reports them. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordProviderCounters(String provider, Integer hitsToday, Integer hitsLimit) {
        if (hitsToday == null && hitsLimit == null) return;
        repository.findByProviderAndUsageDate(provider, today()).ifPresent(u -> {
            if (hitsToday != null) u.setHitsToday(hitsToday);
            if (hitsLimit != null) u.setHitsLimit(hitsLimit);
        });
    }

    @Transactional(readOnly = true)
    public UsageSnapshot today(String provider) {
        return repository.findByProviderAndUsageDate(provider, today())
                .map(u -> new UsageSnapshot(u.getUsageDate(), u.getRequestCount(), u.getHitsToday(), u.getHitsLimit()))
                .orElse(new UsageSnapshot(today(), 0, null, null));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC));
    }

    public record UsageSnapshot(LocalDate date, int requestsMade, Integer providerHitsToday, Integer providerHitsLimit) {
    }
}
