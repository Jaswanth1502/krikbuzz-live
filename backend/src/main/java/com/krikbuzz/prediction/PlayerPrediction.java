package com.krikbuzz.prediction;

import com.krikbuzz.common.BaseEntity;
import com.krikbuzz.match.Match;
import com.krikbuzz.player.Player;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(name = "player_predictions")
public class PlayerPrediction extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "match_id", nullable = false)
    private Match match;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "player_id", nullable = false)
    private Player player;

    @Enumerated(EnumType.STRING)
    @Column(name = "metric", nullable = false, length = 20)
    private PlayerPredictionMetric metric;

    @Column(name = "predicted_value", nullable = false, precision = 8, scale = 2)
    private BigDecimal predictedValue;

    @Column(name = "model_version", nullable = false, length = 50)
    private String modelVersion;

    @Column(name = "evaluated", nullable = false)
    private boolean evaluated;

    public PlayerPrediction() {
    }

    public Match getMatch() {
        return match;
    }

    public void setMatch(Match match) {
        this.match = match;
    }

    public Player getPlayer() {
        return player;
    }

    public void setPlayer(Player player) {
        this.player = player;
    }

    public PlayerPredictionMetric getMetric() {
        return metric;
    }

    public void setMetric(PlayerPredictionMetric metric) {
        this.metric = metric;
    }

    public BigDecimal getPredictedValue() {
        return predictedValue;
    }

    public void setPredictedValue(BigDecimal predictedValue) {
        this.predictedValue = predictedValue;
    }

    public String getModelVersion() {
        return modelVersion;
    }

    public void setModelVersion(String modelVersion) {
        this.modelVersion = modelVersion;
    }

    public boolean isEvaluated() {
        return evaluated;
    }

    public void setEvaluated(boolean evaluated) {
        this.evaluated = evaluated;
    }
}
