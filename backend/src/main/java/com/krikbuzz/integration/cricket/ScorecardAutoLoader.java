package com.krikbuzz.integration.cricket;

import com.krikbuzz.integration.cricket.ScorecardStore.SavedCard;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads the batting and bowling scorecard of every team's real matches, one per tick, without an admin.
 * <ul>
 *   <li>Finished matches first: followed series, then the rest, newest first. Each is loaded once.</li>
 *   <li>Live matches every 30 minutes, only once CricketData has reported that a scorecard costs at most 2 hits.</li>
 *   <li>Never spends hits kept for live scores (India holdback, or {@link #SCORE_RESERVE}) and stays inside its
 *       own daily share, so what does not fit today is loaded on a later day.</li>
 * </ul>
 */
@Component
public class ScorecardAutoLoader {

    private static final Logger log = LoggerFactory.getLogger(ScorecardAutoLoader.class);
    static final int SCORE_RESERVE = 20;
    static final int CHEAP_COST = 2;
    static final Duration LIVE_REFRESH = Duration.ofMinutes(30);
    static final Duration RETRY_AFTER = Duration.ofHours(3);
    private static final Duration LOOK_BACK = Duration.ofDays(4);
    private static final Duration TEST_LOOK_BACK = Duration.ofDays(9);

    private final CricketDataSyncService sync;
    private final ScorecardService scorecards;
    private final ScorecardStore store;
    private final CricketDataSyncStateStore stateStore;
    private final CricketDataProperties props;
    private final ApiUsageService usage;
    private final MatchRepository matches;
    private final Clock clock;
    /** Matches whose card was missing or failed, and when to try again. */
    private final Map<Long, Instant> retryAt = new ConcurrentHashMap<>();

    public ScorecardAutoLoader(CricketDataSyncService sync, ScorecardService scorecards, ScorecardStore store,
                               CricketDataSyncStateStore stateStore, CricketDataProperties props,
                               ApiUsageService usage, MatchRepository matches, Clock clock) {
        this.sync = sync;
        this.scorecards = scorecards;
        this.store = store;
        this.stateStore = stateStore;
        this.props = props;
        this.usage = usage;
        this.matches = matches;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${krikbuzz.cricketdata.scorecard-initial-delay:90s}",
            fixedDelayString = "${krikbuzz.cricketdata.scheduler-tick:1m}")
    void tick() {
        if (props.pollingEnabled() && props.isConfigured()) loadNext();
    }

    /** Loads at most one scorecard. Returns true when one was requested. */
    boolean loadNext() {
        int cost = scorecards.cost();
        int keep = Math.max(SCORE_RESERVE, sync.indiaProtectedRequests());
        if (usage.remaining(CricketDataClient.PROVIDER, props.automaticBudget()) - cost < keep) return false;

        Instant now = clock.instant();
        Map<Long, SavedCard> saved = store.saved();
        List<Match> all = matches.findBySource(MatchSource.CRICKETDATA);
        Set<String> followed = sync.followedSeriesIds();

        int share = props.scorecardAutoDailyHits();
        Optional<Match> next = nextFinished(all, saved, followed, now);
        if (next.isEmpty() && cost <= CHEAP_COST) {
            next = nextLive(all, saved, followed, now);
            share = share * 2 / 3; // the rest of the day's share stays free for matches that finish later
        }
        if (next.isEmpty() || !stateStore.tryReserveAutoScorecardHits(cost, share)) return false;

        Match m = next.get();
        retryAt.put(m.getId(), now.plus(RETRY_AFTER));
        try {
            var card = scorecards.fetch(m, CricketProvider.RequestPriority.AUTOMATIC);
            if (card.available() && (Boolean.TRUE.equals(card.finalCard()) || m.getStatus() != MatchStatus.COMPLETED)) {
                retryAt.remove(m.getId());
            }
            log.info("CricketData scorecard for match {}: available={} final={}", m.getId(), card.available(), card.finalCard());
        } catch (CricketDataException e) {
            log.warn("CricketData scorecard for match {} failed: {} ({})", m.getId(), e.getMessage(), e.kind());
        }
        return true;
    }

    private Optional<Match> nextFinished(List<Match> all, Map<Long, SavedCard> saved, Set<String> followed, Instant now) {
        return all.stream()
                .filter(m -> m.getStatus() == MatchStatus.COMPLETED && m.getExternalId() != null
                        && m.getScheduledStart() != null)
                .filter(m -> m.getScheduledStart().isAfter(
                        now.minus(m.getFormat() == MatchFormat.TEST ? TEST_LOOK_BACK : LOOK_BACK)))
                .filter(m -> !saved.containsKey(m.getId()) || !saved.get(m.getId()).finalCard())
                .filter(m -> mayTry(m, now))
                .min(Comparator.comparing((Match m) -> !isFollowed(m, followed))
                        .thenComparing(Match::getScheduledStart, Comparator.reverseOrder()));
    }

    /** The live match whose card is oldest, or has none. */
    private Optional<Match> nextLive(List<Match> all, Map<Long, SavedCard> saved, Set<String> followed, Instant now) {
        return all.stream()
                .filter(m -> m.getExternalId() != null && m.getStatus() != MatchStatus.SCHEDULED
                        && sync.isMatchActiveForPolling(m, now, followed))
                .filter(m -> mayTry(m, now))
                .filter(m -> !fetchedAt(m, saved).plus(LIVE_REFRESH).isAfter(now))
                .min(Comparator.comparing(m -> fetchedAt(m, saved)));
    }

    private static Instant fetchedAt(Match m, Map<Long, SavedCard> saved) {
        SavedCard card = saved.get(m.getId());
        return card == null ? Instant.EPOCH : card.fetchedAt();
    }

    private boolean mayTry(Match m, Instant now) {
        Instant at = retryAt.get(m.getId());
        return at == null || !now.isBefore(at);
    }

    private static boolean isFollowed(Match m, Set<String> followed) {
        return m.getTournament() != null && m.getTournament().getExternalId() != null
                && followed.contains(m.getTournament().getExternalId());
    }
}
