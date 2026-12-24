-- Live video for a match: a link an admin added after confirming the right to show it (YouTube Live or an HLS
-- stream from a rights holder). One stream per match; removing the match removes its stream.
CREATE TABLE match_video_streams (
    match_id             BIGINT PRIMARY KEY REFERENCES matches (id) ON DELETE CASCADE,
    kind                 VARCHAR(16)  NOT NULL,
    source_url           TEXT         NOT NULL,
    embed_url            TEXT         NOT NULL,
    attribution          VARCHAR(200) NOT NULL,
    rights_confirmed_by  BIGINT       NOT NULL REFERENCES users (id),
    rights_confirmed_at  TIMESTAMPTZ  NOT NULL,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_match_video_kind CHECK (kind IN ('YOUTUBE', 'HLS')),
    CONSTRAINT ck_match_video_https CHECK (embed_url LIKE 'https://%' OR embed_url LIKE 'http://localhost%'
        OR embed_url LIKE 'http://127.0.0.1%')
);
