package com.krikbuzz.prediction;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayerPredictionRepository extends JpaRepository<PlayerPrediction, Long> {
}
