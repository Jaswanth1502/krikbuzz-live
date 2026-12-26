package com.krikbuzz.match;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Reclassifies existing {@code CRICKETDATA} matches on application startup from their stored tournament,
 * teams, and format. Safe to run on every startup: only rows whose category changes are saved, and no
 * match events are published.
 */
@Component
public class MatchCategoryBackfill {

    private static final Logger log = LoggerFactory.getLogger(MatchCategoryBackfill.class);

    private final MatchRepository matches;

    public MatchCategoryBackfill(MatchRepository matches) {
        this.matches = matches;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void onReady() {
        int updated = reclassifyCricketDataMatches();
        if (updated > 0) {
            log.info("Match category backfill updated {} CRICKETDATA match(es)", updated);
        }
    }

    @Transactional
    public int reclassifyCricketDataMatches() {
        List<Match> stored = matches.findBySource(MatchSource.CRICKETDATA);
        int updated = 0;
        for (Match m : stored) {
            String series = m.getTournament() != null ? m.getTournament().getName() : null;
            MatchCategory expected = MatchCategoryClassifier.classify(
                    m.getSource(), m.getFormat(), series,
                    m.getHomeTeam().getName(), m.getAwayTeam().getName());
            if (expected != m.getCategory()) {
                m.setCategory(expected);
                matches.save(m);
                updated++;
            }
        }
        return updated;
    }
}
