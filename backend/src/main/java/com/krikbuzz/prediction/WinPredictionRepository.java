package com.krikbuzz.prediction;

import org.springframework.data.jpa.repository.JpaRepository;

public interface WinPredictionRepository extends JpaRepository<WinPrediction, Long> {
}
