-- Batting and bowling card of a real match, saved once it was fetched from CricketData. It lived only in Redis
-- before, so it was lost when the cache expired. Removing the match removes its card.
CREATE TABLE provider_scorecards (
    match_id    BIGINT PRIMARY KEY REFERENCES matches (id) ON DELETE CASCADE,
    payload     TEXT        NOT NULL,
    final_card  BOOLEAN     NOT NULL,
    fetched_at  TIMESTAMPTZ NOT NULL
);
