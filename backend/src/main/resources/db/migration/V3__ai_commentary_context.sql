-- Stage 11: tie AI outputs to the match position they describe.
ALTER TABLE ai_commentary ADD COLUMN innings_number SMALLINT;
ALTER TABLE ai_commentary ADD COLUMN event_sequence BIGINT;
CREATE UNIQUE INDEX ux_ai_commentary_innings_summary
    ON ai_commentary (match_id, innings_number) WHERE commentary_type = 'INNINGS_SUMMARY';
CREATE UNIQUE INDEX ux_ai_commentary_event
    ON ai_commentary (match_id, event_sequence, commentary_type) WHERE commentary_type IN ('BALL', 'OVER');
ALTER TABLE ai_conversations ADD COLUMN context_sequence BIGINT;
