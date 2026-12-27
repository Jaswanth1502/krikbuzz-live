-- Real players from Cricsheet (https://cricsheet.org, ODC-BY 1.0), loaded by PlayerDirectoryImporter from the
-- files in resources/players.
ALTER TABLE players
    ADD COLUMN aliases        TEXT,
    ADD COLUMN gender         VARCHAR(10),
    ADD COLUMN latest_team    VARCHAR(150),
    ADD COLUMN cricinfo_id    VARCHAR(20),
    ADD COLUMN career_matches INT NOT NULL DEFAULT 0;

-- Every known spelling in lower case without punctuation, words separated by one space ("virat kohli v kohli").
-- PlayerService.words splits a search the same way.
ALTER TABLE players
    ADD COLUMN search_names TEXT GENERATED ALWAYS AS (
        trim(regexp_replace(translate(lower(full_name || ' ' || coalesce(aliases, '')), '''’', ''), '[^[:alnum:]]+', ' ', 'g'))
    ) STORED;
CREATE INDEX ix_players_experience ON players (career_matches DESC, full_name, id);

CREATE TABLE player_careers (
    player_id        BIGINT      NOT NULL REFERENCES players (id) ON DELETE CASCADE,
    format           VARCHAR(20) NOT NULL CHECK (format IN ('TEST', 'ODI', 'T20I', 'IPL', 'WPL', 'OTHER_FIRST_CLASS',
                                                            'OTHER_ONE_DAY', 'OTHER_T20')),
    matches          INT         NOT NULL,
    first_match      DATE        NOT NULL,
    last_match       DATE        NOT NULL,
    bat_innings      INT         NOT NULL,
    runs             INT         NOT NULL,
    balls            INT         NOT NULL,
    outs             INT         NOT NULL,
    fours            INT         NOT NULL,
    sixes            INT         NOT NULL,
    highest          INT         NOT NULL,
    highest_not_out  BOOLEAN     NOT NULL,
    hundreds         INT         NOT NULL,
    fifties          INT         NOT NULL,
    bowl_innings     INT         NOT NULL,
    bowl_balls       INT         NOT NULL,
    bowl_runs        INT         NOT NULL,
    wickets          INT         NOT NULL,
    best_wickets     INT         NOT NULL,
    best_runs        INT         NOT NULL,
    PRIMARY KEY (player_id, format)
);

-- Which version of a bundled data set is loaded, so a restart does not load it again.
CREATE TABLE data_imports (
    name         VARCHAR(50) PRIMARY KEY,
    checksum     CHAR(64)    NOT NULL,
    imported_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
