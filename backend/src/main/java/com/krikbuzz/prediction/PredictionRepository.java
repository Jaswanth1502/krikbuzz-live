package com.krikbuzz.prediction;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PredictionRepository extends JpaRepository<Prediction, Long> {

    Optional<Prediction> findByUserIdAndMatchIdAndPredictionType(Long userId, Long matchId, PredictionType type);

    List<Prediction> findByUserIdAndMatchId(Long userId, Long matchId);

    @EntityGraph(attributePaths = {"match", "match.homeTeam", "match.awayTeam"})
    Page<Prediction> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    @EntityGraph(attributePaths = "user")
    List<Prediction> findByMatchIdAndStatusIn(Long matchId, Collection<PredictionStatus> statuses);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Prediction p set p.status = com.krikbuzz.prediction.PredictionStatus.LOCKED, p.lockedAt = :now "
            + "where p.match.id = :matchId and p.status = com.krikbuzz.prediction.PredictionStatus.OPEN")
    int lockOpen(Long matchId, Instant now);

    @Query("select p.predictedValue as value, count(p) as votes from Prediction p "
            + "where p.match.id = :matchId and p.predictionType = :type group by p.predictedValue")
    List<ValueCount> countByValue(Long matchId, PredictionType type);

    interface ValueCount {
        String getValue();

        long getVotes();
    }
}
