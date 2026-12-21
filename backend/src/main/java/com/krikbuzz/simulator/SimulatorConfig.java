package com.krikbuzz.simulator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;

/** Playing XIs, seed and speed of a simulated match. */
@Entity
@Table(name = "simulator_configs")
public class SimulatorConfig {

    @Id
    @Column(name = "match_id")
    private Long matchId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "home_xi", nullable = false, columnDefinition = "jsonb")
    private List<Long> homeXi;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "away_xi", nullable = false, columnDefinition = "jsonb")
    private List<Long> awayXi;

    @Column(name = "seed", nullable = false)
    private long seed;

    @Column(name = "ball_interval_ms", nullable = false)
    private int ballIntervalMs;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public SimulatorConfig() {
    }

    public SimulatorConfig(Long matchId, List<Long> homeXi, List<Long> awayXi, long seed, int ballIntervalMs) {
        this.matchId = matchId;
        this.homeXi = homeXi;
        this.awayXi = awayXi;
        this.seed = seed;
        this.ballIntervalMs = ballIntervalMs;
    }

    public Long getMatchId() {
        return matchId;
    }

    public List<Long> getHomeXi() {
        return homeXi;
    }

    public List<Long> getAwayXi() {
        return awayXi;
    }

    public long getSeed() {
        return seed;
    }

    public int getBallIntervalMs() {
        return ballIntervalMs;
    }

    public void setBallIntervalMs(int ballIntervalMs) {
        this.ballIntervalMs = ballIntervalMs;
    }
}
