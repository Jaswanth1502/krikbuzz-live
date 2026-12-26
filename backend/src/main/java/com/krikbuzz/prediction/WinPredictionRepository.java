package com.krikbuzz.prediction;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WinPredictionRepository extends JpaRepository<WinPrediction, Long> {

    java.util.List<WinPrediction> findByMatchIdOrderByEventSequenceAsc(long matchId);

    boolean existsByMatchId(long matchId);

    boolean existsByMatchIdAndEventSequenceAndModelVersion(long matchId, long eventSequence, String modelVersion);
}
