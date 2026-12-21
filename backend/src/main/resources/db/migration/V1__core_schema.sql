-- Krikbuzz Live core schema (Stage 2).
-- Enum-like columns are VARCHAR + CHECK so new values can be added with a migration, not a type rewrite.

-- ---------------------------------------------------------------- users & auth
CREATE TABLE users (
    id              BIGSERIAL PRIMARY KEY,
    email           VARCHAR(255) NOT NULL,
    username        VARCHAR(50)  NOT NULL,
    password_hash   VARCHAR(255) NOT NULL,
    display_name    VARCHAR(100),
    role            VARCHAR(20)  NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    enabled         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));
CREATE UNIQUE INDEX ux_users_username ON users (lower(username));

CREATE TABLE refresh_tokens (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash  VARCHAR(128) NOT NULL UNIQUE,
    expires_at  TIMESTAMPTZ  NOT NULL,
    revoked_at  TIMESTAMPTZ,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_refresh_tokens_user ON refresh_tokens (user_id);

-- ---------------------------------------------------------------- reference data
CREATE TABLE tournaments (
    id               BIGSERIAL PRIMARY KEY,
    name             VARCHAR(200) NOT NULL,
    format           VARCHAR(20)  NOT NULL CHECK (format IN ('T20', 'ODI', 'TEST', 'CUSTOM')),
    start_date       DATE,
    end_date         DATE,
    external_source  VARCHAR(30),
    external_id      VARCHAR(100),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ux_tournaments_external UNIQUE (external_source, external_id),
    CONSTRAINT ck_tournaments_dates CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
);

CREATE TABLE teams (
    id               BIGSERIAL PRIMARY KEY,
    name             VARCHAR(150) NOT NULL,
    short_name       VARCHAR(10)  NOT NULL,
    country          VARCHAR(100),
    logo_url         VARCHAR(500),
    external_source  VARCHAR(30),
    external_id      VARCHAR(100),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ux_teams_external UNIQUE (external_source, external_id)
);
CREATE INDEX ix_teams_name ON teams (lower(name));

CREATE TABLE players (
    id               BIGSERIAL PRIMARY KEY,
    full_name        VARCHAR(150) NOT NULL,
    team_id          BIGINT REFERENCES teams (id) ON DELETE SET NULL,
    role             VARCHAR(20) CHECK (role IN ('BATTER', 'BOWLER', 'ALL_ROUNDER', 'WICKET_KEEPER')),
    batting_style    VARCHAR(50),
    bowling_style    VARCHAR(80),
    country          VARCHAR(100),
    date_of_birth    DATE,
    external_source  VARCHAR(30),
    external_id      VARCHAR(100),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ux_players_external UNIQUE (external_source, external_id)
);
CREATE INDEX ix_players_team ON players (team_id);
CREATE INDEX ix_players_name ON players (lower(full_name));

-- ---------------------------------------------------------------- matches
CREATE TABLE matches (
    id                   BIGSERIAL PRIMARY KEY,
    source               VARCHAR(20)  NOT NULL CHECK (source IN ('SIMULATED', 'CRICKETDATA')),
    external_id          VARCHAR(100),
    tournament_id        BIGINT REFERENCES tournaments (id) ON DELETE SET NULL,
    home_team_id         BIGINT       NOT NULL REFERENCES teams (id),
    away_team_id         BIGINT       NOT NULL REFERENCES teams (id),
    format               VARCHAR(20)  NOT NULL CHECK (format IN ('T20', 'ODI', 'TEST', 'CUSTOM')),
    overs_per_innings    INT CHECK (overs_per_innings IS NULL OR overs_per_innings BETWEEN 1 AND 50),
    venue                VARCHAR(200),
    scheduled_start      TIMESTAMPTZ,
    status               VARCHAR(20)  NOT NULL DEFAULT 'SCHEDULED'
                             CHECK (status IN ('SCHEDULED', 'LIVE', 'PAUSED', 'INNINGS_BREAK', 'COMPLETED', 'ABANDONED')),
    toss_winner_team_id  BIGINT REFERENCES teams (id),
    toss_decision        VARCHAR(10) CHECK (toss_decision IN ('BAT', 'BOWL')),
    winner_team_id       BIGINT REFERENCES teams (id),
    result_text          VARCHAR(300),
    version              BIGINT       NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ux_matches_external UNIQUE (source, external_id),
    CONSTRAINT ck_matches_distinct_teams CHECK (home_team_id <> away_team_id),
    CONSTRAINT ck_matches_external_id CHECK (source = 'SIMULATED' OR external_id IS NOT NULL)
);
CREATE INDEX ix_matches_status ON matches (status);
CREATE INDEX ix_matches_scheduled_start ON matches (scheduled_start);
CREATE INDEX ix_matches_tournament ON matches (tournament_id);

CREATE TABLE innings (
    id               BIGSERIAL PRIMARY KEY,
    match_id         BIGINT      NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    innings_number   SMALLINT    NOT NULL CHECK (innings_number BETWEEN 1 AND 4),
    batting_team_id  BIGINT      NOT NULL REFERENCES teams (id),
    bowling_team_id  BIGINT      NOT NULL REFERENCES teams (id),
    runs             INT         NOT NULL DEFAULT 0 CHECK (runs >= 0),
    wickets          SMALLINT    NOT NULL DEFAULT 0 CHECK (wickets BETWEEN 0 AND 10),
    legal_balls      INT         NOT NULL DEFAULT 0 CHECK (legal_balls >= 0),
    extras           INT         NOT NULL DEFAULT 0 CHECK (extras >= 0),
    target           INT CHECK (target IS NULL OR target > 0),
    status           VARCHAR(20) NOT NULL DEFAULT 'NOT_STARTED'
                         CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'COMPLETED')),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ux_innings_match_number UNIQUE (match_id, innings_number),
    CONSTRAINT ck_innings_distinct_teams CHECK (batting_team_id <> bowling_team_id)
);

-- Canonical event log shared by the simulator and CricketData. Append-only.
CREATE TABLE match_events (
    id                 BIGSERIAL PRIMARY KEY,
    match_id           BIGINT      NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    sequence           BIGINT      NOT NULL CHECK (sequence > 0),
    event_type         VARCHAR(30) NOT NULL CHECK (event_type IN (
                           'MATCH_CREATED', 'TOSS', 'MATCH_STARTED', 'INNINGS_STARTED', 'DELIVERY',
                           'OVER_COMPLETED', 'INNINGS_COMPLETED', 'MATCH_PAUSED', 'MATCH_RESUMED',
                           'MATCH_COMPLETED', 'SCORE_SNAPSHOT', 'STATUS_CHANGED')),
    source             VARCHAR(20) NOT NULL CHECK (source IN ('SIMULATED', 'CRICKETDATA')),
    external_event_id  VARCHAR(150),
    payload            JSONB       NOT NULL,
    occurred_at        TIMESTAMPTZ NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ux_match_events_sequence UNIQUE (match_id, sequence),
    CONSTRAINT ux_match_events_external UNIQUE (match_id, source, external_event_id)
);

CREATE TABLE deliveries (
    id                   BIGSERIAL PRIMARY KEY,
    innings_id           BIGINT      NOT NULL REFERENCES innings (id) ON DELETE CASCADE,
    match_event_id       BIGINT      NOT NULL UNIQUE REFERENCES match_events (id) ON DELETE CASCADE,
    over_number          INT         NOT NULL CHECK (over_number >= 0),
    ball_in_over         SMALLINT    NOT NULL CHECK (ball_in_over >= 1),
    legal                BOOLEAN     NOT NULL,
    batter_id            BIGINT      REFERENCES players (id),
    non_striker_id       BIGINT      REFERENCES players (id),
    bowler_id            BIGINT      REFERENCES players (id),
    runs_batter          SMALLINT    NOT NULL DEFAULT 0 CHECK (runs_batter BETWEEN 0 AND 7),
    extras_type          VARCHAR(10) CHECK (extras_type IN ('WIDE', 'NO_BALL', 'BYE', 'LEG_BYE', 'PENALTY')),
    extras_runs          SMALLINT    NOT NULL DEFAULT 0 CHECK (extras_runs >= 0),
    is_wicket            BOOLEAN     NOT NULL DEFAULT FALSE,
    wicket_type          VARCHAR(20) CHECK (wicket_type IN ('BOWLED', 'CAUGHT', 'LBW', 'RUN_OUT', 'STUMPED',
                                                            'HIT_WICKET', 'RETIRED_OUT', 'OBSTRUCTING_FIELD',
                                                            'TIMED_OUT', 'HANDLED_BALL')),
    dismissed_player_id  BIGINT      REFERENCES players (id),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_deliveries_wicket CHECK (is_wicket = (wicket_type IS NOT NULL))
);
CREATE INDEX ix_deliveries_innings_over ON deliveries (innings_id, over_number, ball_in_over);
CREATE INDEX ix_deliveries_batter ON deliveries (batter_id);
CREATE INDEX ix_deliveries_bowler ON deliveries (bowler_id);

-- One row per match: the latest computed state, for fast reads and reconnects.
CREATE TABLE match_states (
    match_id        BIGINT PRIMARY KEY REFERENCES matches (id) ON DELETE CASCADE,
    last_sequence   BIGINT      NOT NULL DEFAULT 0 CHECK (last_sequence >= 0),
    state           JSONB       NOT NULL,
    version         BIGINT      NOT NULL DEFAULT 0,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------- fans
CREATE TABLE predictions (
    id               BIGSERIAL PRIMARY KEY,
    user_id          BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    match_id         BIGINT      NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    prediction_type  VARCHAR(30) NOT NULL CHECK (prediction_type IN ('MATCH_WINNER', 'TOP_SCORER', 'TOP_WICKET_TAKER',
                                                                     'FIRST_INNINGS_SCORE')),
    predicted_value  VARCHAR(100) NOT NULL,
    status           VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'LOCKED', 'WON', 'LOST', 'VOID')),
    points_awarded   INT         NOT NULL DEFAULT 0,
    locked_at        TIMESTAMPTZ,
    settled_at       TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ux_predictions_user_match_type UNIQUE (user_id, match_id, prediction_type)
);
CREATE INDEX ix_predictions_match_status ON predictions (match_id, status);

CREATE TABLE leaderboard_entries (
    id               BIGSERIAL PRIMARY KEY,
    user_id          BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    scope            VARCHAR(20) NOT NULL CHECK (scope IN ('GLOBAL', 'TOURNAMENT', 'MATCH')),
    scope_ref        BIGINT      NOT NULL DEFAULT 0,  -- 0 for GLOBAL, otherwise tournament or match id
    points           INT         NOT NULL DEFAULT 0,
    correct_count    INT         NOT NULL DEFAULT 0 CHECK (correct_count >= 0),
    total_count      INT         NOT NULL DEFAULT 0 CHECK (total_count >= correct_count),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ux_leaderboard_user_scope UNIQUE (user_id, scope, scope_ref)
);
CREATE INDEX ix_leaderboard_scope_points ON leaderboard_entries (scope, scope_ref, points DESC);

CREATE TABLE chat_messages (
    id                 BIGSERIAL PRIMARY KEY,
    match_id           BIGINT       NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    user_id            BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    content            VARCHAR(500) NOT NULL CHECK (length(trim(content)) > 0),
    status             VARCHAR(10)  NOT NULL DEFAULT 'VISIBLE' CHECK (status IN ('VISIBLE', 'HIDDEN', 'FLAGGED')),
    moderation_reason  VARCHAR(200),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_chat_messages_match_time ON chat_messages (match_id, created_at);

-- ---------------------------------------------------------------- AI & ML outputs
CREATE TABLE ai_commentary (
    id               BIGSERIAL PRIMARY KEY,
    match_id         BIGINT      NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    match_event_id   BIGINT      REFERENCES match_events (id) ON DELETE SET NULL,
    commentary_type  VARCHAR(20) NOT NULL CHECK (commentary_type IN ('BALL', 'OVER', 'INNINGS_SUMMARY', 'INSIGHT')),
    content          TEXT        NOT NULL,
    model            VARCHAR(100) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_ai_commentary_match ON ai_commentary (match_id, created_at);

CREATE TABLE ai_conversations (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    match_id    BIGINT       REFERENCES matches (id) ON DELETE SET NULL,
    question    TEXT         NOT NULL,
    answer      TEXT,
    model       VARCHAR(100),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_ai_conversations_user ON ai_conversations (user_id, created_at);

CREATE TABLE win_predictions (
    id               BIGSERIAL PRIMARY KEY,
    match_id         BIGINT        NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    event_sequence   BIGINT        NOT NULL,
    home_win_prob    NUMERIC(5, 4) NOT NULL CHECK (home_win_prob BETWEEN 0 AND 1),
    away_win_prob    NUMERIC(5, 4) NOT NULL CHECK (away_win_prob BETWEEN 0 AND 1),
    draw_prob        NUMERIC(5, 4) NOT NULL DEFAULT 0 CHECK (draw_prob BETWEEN 0 AND 1),
    model_version    VARCHAR(50)   NOT NULL,
    evaluated        BOOLEAN       NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT ux_win_predictions_match_seq_model UNIQUE (match_id, event_sequence, model_version)
);

CREATE TABLE player_predictions (
    id               BIGSERIAL PRIMARY KEY,
    match_id         BIGINT         NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    player_id        BIGINT         NOT NULL REFERENCES players (id) ON DELETE CASCADE,
    metric           VARCHAR(20)    NOT NULL CHECK (metric IN ('RUNS', 'WICKETS', 'STRIKE_RATE', 'ECONOMY')),
    predicted_value  NUMERIC(8, 2)  NOT NULL,
    model_version    VARCHAR(50)    NOT NULL,
    evaluated        BOOLEAN        NOT NULL,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX ix_player_predictions_match_player ON player_predictions (match_id, player_id);

-- ---------------------------------------------------------------- external API usage
CREATE TABLE api_usage (
    id            BIGSERIAL PRIMARY KEY,
    provider      VARCHAR(30)  NOT NULL,
    usage_date    DATE         NOT NULL,
    request_count INT          NOT NULL DEFAULT 0,
    hits_today    INT,
    hits_limit    INT,
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ux_api_usage_provider_date UNIQUE (provider, usage_date)
);
