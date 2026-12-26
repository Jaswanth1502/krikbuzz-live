ALTER TABLE matches
    ADD COLUMN category VARCHAR(20) NOT NULL DEFAULT 'OTHER';

ALTER TABLE matches
    ADD CONSTRAINT ck_matches_category
        CHECK (category IN ('INTERNATIONAL', 'LEAGUES', 'DOMESTIC', 'WOMEN', 'OTHER'));

CREATE INDEX idx_matches_category ON matches (category);
