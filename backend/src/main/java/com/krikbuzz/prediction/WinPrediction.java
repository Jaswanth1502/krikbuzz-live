package com.krikbuzz.prediction;

import com.krikbuzz.common.BaseEntity;
import com.krikbuzz.match.Match;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(name = "win_predictions")
public class WinPrediction extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "match_id", nullable = false)
    private Match match;

    @Column(name = "event_sequence", nullable = false)
    private long eventSequence;

    @Column(name = "home_win_prob", nullable = false, precision = 5, scale = 4)
    private BigDecimal homeWinProb;

    @Column(name = "away_win_prob", nullable = false, precision = 5, scale = 4)
    private BigDecimal awayWinProb;

    @Column(name = "draw_prob", nullable = false, precision = 5, scale = 4)
    private BigDecimal drawProb = BigDecimal.ZERO;

    @Column(name = "model_version", nullable = false, length = 50)
    private String modelVersion;

    @Column(name = "evaluated", nullable = false)
    private boolean evaluated;

    public WinPrediction() {
    }

    public Match getMatch() {
        return match;
    }

    public void setMatch(Match match) {
        this.match = match;
    }

    public long getEventSequence() {
        return eventSequence;
    }

    public void setEventSequence(long eventSequence) {
        this.eventSequence = eventSequence;
    }

    public BigDecimal getHomeWinProb() {
        return homeWinProb;
    }

    public void setHomeWinProb(BigDecimal homeWinProb) {
        this.homeWinProb = homeWinProb;
    }

    public BigDecimal getAwayWinProb() {
        return awayWinProb;
    }

    public void setAwayWinProb(BigDecimal awayWinProb) {
        this.awayWinProb = awayWinProb;
    }

    public BigDecimal getDrawProb() {
        return drawProb;
    }

    public void setDrawProb(BigDecimal drawProb) {
        this.drawProb = drawProb;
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
