package com.krikbuzz.integration.cricket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Central poller. The backend fetches once and shares the result with every client, so the number of
 * provider requests is independent of the number of connected users.
 */
@Service
public class CricketDataSyncService {

    private static final Logger log = LoggerFactory.getLogger(CricketDataSyncService.class);

    private final CricketDataProvider provider;
    private final ProviderMatchImporter importer;
    private final CricketDataProperties props;
    private final ReentrantLock lock = new ReentrantLock();

    public CricketDataSyncService(CricketDataProvider provider, ProviderMatchImporter importer,
                                  CricketDataProperties props) {
        this.provider = provider;
        this.importer = importer;
        this.props = props;
    }

    public ProviderMatchImporter.ImportResult syncCurrentMatches(CricketProvider.RequestPriority priority) {
        if (!lock.tryLock()) {
            throw new CricketDataException(CricketDataException.Kind.RATE_LIMITED, "A sync is already running");
        }
        try {
            Map<String, ProviderMatch> merged = new LinkedHashMap<>();
            for (ProviderMatch pm : provider.currentMatches(priority)) {
                merged.put(pm.externalId(), pm);
            }
            try {
                for (ProviderMatch pm : provider.allMatches(priority)) {
                    merged.putIfAbsent(pm.externalId(), pm);
                }
            } catch (CricketDataException e) {
                log.warn("CricketData /matches fetch skipped: {} ({})", e.getMessage(), e.kind());
            }
            return importer.importAll(new ArrayList<>(merged.values()));
        } finally {
            lock.unlock();
        }
    }

    /** Refreshes one match from {@code match_info}, which also carries toss and winner. Uses one manual call. */
    public ProviderMatchImporter.ImportResult syncMatch(String externalId) {
        ProviderMatch pm = provider.match(externalId, CricketProvider.RequestPriority.MANUAL)
                .orElseThrow(() -> new CricketDataException(CricketDataException.Kind.BAD_RESPONSE,
                        "CricketData returned no match for that id"));
        return importer.importAll(List.of(pm));
    }

    @Scheduled(initialDelayString = "${krikbuzz.cricketdata.poll-initial-delay:60s}",
            fixedDelayString = "${krikbuzz.cricketdata.current-matches-cache-ttl:10m}")
    void poll() {
        if (!props.pollingEnabled() || !props.isConfigured()) return;
        try {
            ProviderMatchImporter.ImportResult r = syncCurrentMatches(CricketProvider.RequestPriority.AUTOMATIC);
            log.info("CricketData poll: {}", r);
        } catch (CricketDataException e) {
            log.warn("CricketData poll skipped: {} ({})", e.getMessage(), e.kind());
        }
    }
}
