# Database schema

PostgreSQL 16, owned by Flyway (`backend/src/main/resources/db/migration`). Hibernate runs with
`ddl-auto=validate` and never changes the schema. Enum-like columns are `VARCHAR` + `CHECK`.

## Migrations

| Version | File | Content |
|---|---|---|
| V1 | `V1__core_schema.sql` | All core tables below |
| V2 | `V2__simulator.sql` | `simulator_configs`; adds `BATTER_IN` to `match_events.event_type` |
| V3 | `V3__ai_commentary_context.sql` | `ai_commentary.innings_number`, `event_sequence` (unique per moment / innings summary); `ai_conversations.context_sequence` |
| V4 | `V4__match_video.sql` | `match_video_streams` (one licensed stream link per match) |
| V5 | `V5__match_category.sql` | `matches.category` (`INTERNATIONAL`, `LEAGUES`, `DOMESTIC`, `WOMEN`, `OTHER`; default `OTHER`) with CHECK constraint and index |
| V6 | `V6__provider_scorecards.sql` | `provider_scorecards` (saved batting and bowling card of a real match as JSON, one per match; removed with the match). Adds a table only, existing data is untouched |
| V7 | `V7__official_watch_links.sql` | `official_watch_links` (the official broadcaster page of a series, for the "Watch live on …" button). Adds a table only |
| V8 | `V8__player_directory.sql` | `players`: other spellings, gender, latest team, ESPNcricinfo id, match count and the generated `search_names`; `player_careers`; `data_imports`. Existing players are kept |

## Tables

| Table | Entity (package) | Key constraints and indexes |
|---|---|---|
| `users` | User (user) | unique `lower(email)`, unique `lower(username)`; role ∈ USER, ADMIN |
| `refresh_tokens` | RefreshToken (auth) | FK user (cascade); unique `token_hash` (tokens stored hashed only) |
| `tournaments` | Tournament (tournament) | unique (external_source, external_id); end ≥ start |
| `teams` | Team (team) | unique (external_source, external_id); index `lower(name)` |
| `players` | Player (player) | FK team (set null); unique external id; index team, `lower(full_name)`, experience; `search_names` is generated from the name and its other spellings |
| `player_careers` | none, read with JDBC (player) | PK (player, format); FK player (cascade); real players only |
| `data_imports` | none (player) | checksum of the bundled player files that are loaded |
| `matches` | Match (match) | source ∈ SIMULATED, CRICKETDATA; category ∈ INTERNATIONAL, LEAGUES, DOMESTIC, WOMEN, OTHER; unique (source, external_id); home ≠ away; CRICKETDATA requires external_id; optimistic `version`; indexes status, scheduled_start, tournament, category |
| `innings` | Innings (innings) | FK match (cascade); unique (match_id, innings_number 1–4); wickets 0–10 |
| `match_events` | MatchEvent (match) | append-only canonical log; unique (match_id, sequence) for ordering/replay; unique (match_id, source, external_event_id) for dedupe; `payload` JSONB |
| `deliveries` | Delivery (delivery) | FK innings, unique FK match_event; `is_wicket ⇔ wicket_type`; index (innings, over, ball), batter, bowler |
| `match_states` | MatchState (match) | PK = match_id; `last_sequence`; `state` JSONB; optimistic `version` |
| `predictions` | Prediction (prediction) | unique (user, match, type); status OPEN/LOCKED/WON/LOST/VOID |
| `leaderboard_entries` | LeaderboardEntry (leaderboard) | unique (user, scope, scope_ref) — scope_ref 0 = global; index (scope, scope_ref, points desc) |
| `chat_messages` | ChatMessage (chat) | non-blank content ≤ 500; index (match, created_at) |
| `ai_commentary` | AICommentary (ai) | FK match, optional FK event |
| `ai_conversations` | AIConversation (ai) | FK user, optional FK match |
| `win_predictions` | WinPrediction (prediction) | probabilities in [0,1]; `evaluated` flag; unique (match, event_sequence, model_version) |
| `player_predictions` | PlayerPrediction (prediction) | `evaluated` flag |
| `simulator_configs` | SimulatorConfig (simulator) | PK/FK match (cascade); ordered XIs as JSONB; seed; ball interval 50–60000 ms |
| `match_video_streams` | MatchVideoStream (video) | PK/FK match (cascade); kind YOUTUBE/HLS; embed URL must be https (http only for localhost); FK `rights_confirmed_by` user + timestamp |
| `official_watch_links` | OfficialWatchLink (video) | PK/FK tournament (cascade); url must be https |
| `api_usage` | ApiUsage (integration.cricket) | unique (provider, usage_date) — daily quota tracking |

## Transaction boundaries (planned use)

- Event ingestion (Stage 7): insert `match_events` + `deliveries` + update `innings` and `match_states` in one transaction; WebSocket publish only after commit.
- Prediction settlement (Stage 9): update predictions and leaderboard entries in one transaction.

## Data safety

No migration drops or rewrites data. Changes are additive new versions (V2, V3, …); applied migrations are never edited.
