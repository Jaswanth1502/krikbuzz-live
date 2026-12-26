-- "Watch live on ..." button for matches whose video may only be shown by the broadcaster. An admin saves the
-- official page once per series and every match of that series shows it. Adds a table only.
CREATE TABLE official_watch_links (
    tournament_id  BIGINT PRIMARY KEY REFERENCES tournaments (id) ON DELETE CASCADE,
    name           VARCHAR(60)  NOT NULL,
    url            TEXT         NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_official_watch_https CHECK (url LIKE 'https://%')
);
