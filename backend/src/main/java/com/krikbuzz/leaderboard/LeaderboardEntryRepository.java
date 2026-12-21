package com.krikbuzz.leaderboard;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface LeaderboardEntryRepository extends JpaRepository<LeaderboardEntry, Long> {

    /** Atomic add-to-score; safe under concurrent settlements. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO leaderboard_entries (user_id, scope, scope_ref, points, correct_count, total_count, updated_at)
            VALUES (:userId, :scope, :scopeRef, :points, :correct, 1, now())
            ON CONFLICT (user_id, scope, scope_ref) DO UPDATE SET
                points = leaderboard_entries.points + EXCLUDED.points,
                correct_count = leaderboard_entries.correct_count + EXCLUDED.correct_count,
                total_count = leaderboard_entries.total_count + 1,
                updated_at = now()
            """)
    void add(long userId, String scope, long scopeRef, int points, int correct);

    /** Competition ranking (1, 2, 2, 4): points, then correct predictions. */
    @Query(nativeQuery = true, value = """
            SELECT r.rank, r.user_id AS userId, u.username, u.display_name AS displayName,
                   r.points, r.correct_count AS correctCount, r.total_count AS totalCount
            FROM (SELECT e.*, RANK() OVER (ORDER BY e.points DESC, e.correct_count DESC) AS rank
                  FROM leaderboard_entries e WHERE e.scope = :scope AND e.scope_ref = :scopeRef) r
            JOIN users u ON u.id = r.user_id
            ORDER BY r.rank, u.username
            LIMIT :limit OFFSET :offset
            """)
    List<RankRow> ranking(String scope, long scopeRef, int limit, long offset);

    @Query(nativeQuery = true, value = """
            SELECT r.rank, r.user_id AS userId, u.username, u.display_name AS displayName,
                   r.points, r.correct_count AS correctCount, r.total_count AS totalCount
            FROM (SELECT e.*, RANK() OVER (ORDER BY e.points DESC, e.correct_count DESC) AS rank
                  FROM leaderboard_entries e WHERE e.scope = :scope AND e.scope_ref = :scopeRef) r
            JOIN users u ON u.id = r.user_id
            WHERE r.user_id = :userId
            """)
    Optional<RankRow> rankOf(String scope, long scopeRef, long userId);

    @Query(nativeQuery = true,
            value = "SELECT count(*) FROM leaderboard_entries WHERE scope = :scope AND scope_ref = :scopeRef")
    long countEntries(String scope, long scopeRef);

    interface RankRow {
        long getRank();

        long getUserId();

        String getUsername();

        String getDisplayName();

        int getPoints();

        int getCorrectCount();

        int getTotalCount();
    }
}
