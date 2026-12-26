package com.krikbuzz.integration.cricket;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoreSnapshot;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;

/**
 * Turns imported provider snapshots into SCORE_SNAPSHOT match events (same transaction as the import).
 * The external event id is a hash of the score content, so polling an unchanged score stores nothing new.
 * If an incoming snapshot has no score lines, any existing stored score lines are preserved.
 */
@Component
public class ProviderSnapshotRecorder {

    private final MatchRepository matches;
    private final MatchEventStore store;
    private final Clock clock;

    public ProviderSnapshotRecorder(MatchRepository matches, MatchEventStore store, Clock clock) {
        this.matches = matches;
        this.store = store;
        this.clock = clock;
    }

    @EventListener
    public void on(ProviderSnapshotReceived e) {
        ProviderMatch pm = e.snapshot();
        if (pm.scores().isEmpty() && pm.statusText() == null) return;
        Match match = matches.findById(e.matchId()).orElseThrow();
        List<ScoreSnapshot.Line> lines = pm.scores().stream()
                .map(s -> new ScoreSnapshot.Line(s.inning(), s.runs(), s.wickets(), s.overs())).toList();
        if (lines.isEmpty()) {
            MatchScoreState existing = store.currentState(e.matchId());
            if (existing != null && existing.snapshot != null && !existing.snapshot.lines().isEmpty()) {
                lines = existing.snapshot.lines();
            }
        }
        ScoreSnapshot snapshot = new ScoreSnapshot(pm.provider(), pm.statusText(), lines, clock.instant());
        store.appendSnapshot(match, MatchSource.valueOf(pm.provider()), snapshot, contentId(pm.statusText(), lines));
    }

    static String contentId(String statusText, List<ScoreSnapshot.Line> lines) {
        StringBuilder sb = new StringBuilder("snap|").append(statusText);
        lines.forEach(l -> sb.append('|').append(l.inning()).append(':').append(l.runs()).append('/')
                .append(l.wickets()).append('@').append(l.overs()));
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return "snap-" + HexFormat.of().formatHex(d, 0, 20);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
