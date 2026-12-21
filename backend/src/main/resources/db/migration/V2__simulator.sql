-- Stage 6: demo simulator configuration and the BATTER_IN event type.

ALTER TABLE match_events DROP CONSTRAINT match_events_event_type_check;
ALTER TABLE match_events ADD CONSTRAINT match_events_event_type_check CHECK (event_type IN (
    'MATCH_CREATED', 'TOSS', 'MATCH_STARTED', 'INNINGS_STARTED', 'DELIVERY', 'BATTER_IN',
    'OVER_COMPLETED', 'INNINGS_COMPLETED', 'MATCH_PAUSED', 'MATCH_RESUMED',
    'MATCH_COMPLETED', 'SCORE_SNAPSHOT', 'STATUS_CHANGED'));

CREATE TABLE simulator_configs (
    match_id          BIGINT PRIMARY KEY REFERENCES matches (id) ON DELETE CASCADE,
    home_xi           JSONB       NOT NULL,   -- ordered batting order, 11 player ids
    away_xi           JSONB       NOT NULL,
    seed              BIGINT      NOT NULL,   -- deterministic generator: same seed => same match
    ball_interval_ms  INT         NOT NULL CHECK (ball_interval_ms BETWEEN 50 AND 60000),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
