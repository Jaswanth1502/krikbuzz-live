package com.krikbuzz.leaderboard;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class LeaderboardService {

    private final LeaderboardEntryRepository entries;

    public LeaderboardService(LeaderboardEntryRepository entries) {
        this.entries = entries;
    }

    public record Row(long rank, long userId, String username, String displayName, int points, int correct,
                      int total) {
        static Row of(LeaderboardEntryRepository.RankRow r) {
            return new Row(r.getRank(), r.getUserId(), r.getUsername(), r.getDisplayName(), r.getPoints(),
                    r.getCorrectCount(), r.getTotalCount());
        }
    }

    public record Board(LeaderboardScope scope, long ref, long totalEntries, int page, int size, List<Row> rows,
                        Row me) {
    }

    /** Adds one settled prediction to the global, match and (if any) tournament boards. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(long userId, long matchId, Long tournamentId, int points, boolean correct) {
        int c = correct ? 1 : 0;
        entries.add(userId, LeaderboardScope.GLOBAL.name(), 0, points, c);
        entries.add(userId, LeaderboardScope.MATCH.name(), matchId, points, c);
        if (tournamentId != null) entries.add(userId, LeaderboardScope.TOURNAMENT.name(), tournamentId, points, c);
    }

    @Transactional(readOnly = true)
    public Board board(LeaderboardScope scope, long ref, int page, int size, Long viewerId) {
        long scopeRef = scope == LeaderboardScope.GLOBAL ? 0 : ref;
        List<Row> rows = entries.ranking(scope.name(), scopeRef, size, (long) page * size).stream().map(Row::of).toList();
        Row me = viewerId == null ? null : entries.rankOf(scope.name(), scopeRef, viewerId).map(Row::of).orElse(null);
        return new Board(scope, scopeRef, entries.countEntries(scope.name(), scopeRef), page, size, rows, me);
    }
}
