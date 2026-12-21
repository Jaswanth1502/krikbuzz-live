package com.krikbuzz.integration.cricket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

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
            return importer.importAll(provider.currentMatches(priority));
        } finally {
            lock.unlock();
        }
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
