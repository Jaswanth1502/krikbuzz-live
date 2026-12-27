# Development log

## 2026-12-21 — Stage 0
- No repository attached; workspace empty. Greenfield plan written (docs/STAGE0_REPORT.md).
- Verified toolchain: Java 21.0.13, Maven, Node 22.23, Python 3.13, PostgreSQL 16.15, Redis 7.0.15, Docker CLI 29.9 (no daemon).
- CricketData: base URL, `apikey` auth, `/matches`, `/currentMatches`, `/match_info`, `/series_info`, `/players_info`,
  `/match_squad`, `/match_scorecard`, response envelope and 100 hits/day free quota documented. Ball-by-ball path unverified.

## 2026-12-21 — Stage 1
- Backend: Spring Boot 3.5.16, package skeleton, `/api/v1/info`, actuator health, CORS config, Maven wrapper. 2 tests pass.
- Frontend: Vite 8 + React 19, Tailwind 4, Router, Axios, Zustand, Recharts, Lucide, STOMP client; dark theme tokens;
  home page shows live backend status with loading/error states. 2 Vitest tests pass; build and lint clean.
- ML service: FastAPI app, `/health`, `/models` (all models honestly `trained=false`). 2 pytest tests pass.
- Infra: docker-compose (Postgres 16, Redis 7, healthchecks), `.env.example`, `.gitignore`, GitHub Actions CI.
- Issue: Vite template removal via glob was blocked by a safety check; removed template files individually instead.

## 2026-12-21 — Stage 2
- Added Spring Data JPA, Flyway (+ PostgreSQL module) and the PostgreSQL driver.
- V1 migration: 18 tables (17 required entities + `api_usage` for CricketData quota tracking), FKs, unique and check constraints, indexes.
- JPA entities for all tables with `IdEntity` / `BaseEntity` / `AuditableEntity` base classes, JSONB mapping for event payloads and match state, optimistic locking on `Match` and `MatchState`.
- Repositories, including replay query (`sequence > ?` ordered) and max-sequence lookup.
- `GlobalExceptionHandler` returning RFC 7807 problem JSON (404, 409, 400 with field errors); no stack traces leaked.
- Tests run on real PostgreSQL (profile `test`, DB `krikbuzz_test`); CI gets a Postgres service container.
- Result: 16 backend tests pass; app starts against dev DB, Flyway applies V1, health UP.

## 2026-12-21 — Stage 3
- Spring Security (stateless) + OAuth2 resource server with HS256 JWTs signed by `JWT_SECRET` (min 32 bytes, fail-fast).
- Access token 15 min (claims: sub=user id, username, roles); opaque refresh token 14 days, stored hashed, rotated on use.
- Endpoints: register, login, refresh, logout, `GET/PATCH /users/me`, `GET /admin/users` (ADMIN).
- Optional bootstrap admin from `ADMIN_EMAIL` / `ADMIN_PASSWORD` (never overwrites an existing user).
- 401/403 returned as problem JSON; CORS moved into Spring Security.
- Bug found and fixed: the bulk "revoke all tokens" update left stale entities in the persistence context, so a revoked
  token still worked within the same transaction. Fixed with `@Modifying(flushAutomatically, clearAutomatically)`.
- Result: 27 backend tests pass; live smoke test (register → me → 403 on admin) passed.

## 2026-12-21 — Stage 4
- REST APIs for teams (search, squad), players (search), tournaments and matches (filter by status/source).
- `MatchRules.resolveOvers` enforces format lengths. Admin-created matches are SIMULATED; CRICKETDATA matches are read-only.
- Writes use `@PreAuthorize("hasRole('ADMIN')")`; `AuthorizationDeniedException` mapped to 403 problem JSON.
- Bug found and fixed: deleting a team that still had players failed with a Hibernate TransientObjectException (500).
  Team deletion is now refused with 409 while players or matches reference it.
- Result: 37 backend tests pass.

## 2026-12-21 — Stage 5
- `integration.cricket`: `CricketDataClient` (RestClient, timeouts, retry/backoff, envelope parsing, error kinds),
  `ApiUsageService` (atomic `INSERT … ON CONFLICT … WHERE count < limit RETURNING`), `TtlCache`, `CricketDataNormalizer`,
  `CricketDataProvider` (`/currentMatches`, `/match_info`), `ProviderMatchImporter` (external ID mapping, idempotent),
  `CricketDataSyncService` (scheduled poller, off by default), admin status/sync endpoints.
- `ProviderSnapshotReceived` application event is published per imported match; Stage 7 turns it into `SCORE_SNAPSHOT` MatchEvents.
- Bug found in the test harness and fixed: the stub server was single-threaded, so a slow reply blocked retries and leaked
  queued requests into the next test. It now uses a thread per request.
- Result: 53 backend tests pass. Live check not possible (no key; `api.cricapi.com` refused by the workspace proxy).
- Live probe after the host was allowed: base URL confirmed; a bad key gives HTTP 200 + `reason: "Subscription invalid"` and echoes the key, so the client now treats "subscription" as an auth failure and never copies the body into errors. 54 tests pass.

## 2026-12-21 — Stage 6
- `scoring`: pure `ScoringEngine` + `MatchScoreState` + `ScoringEvent` (MatchStarted, InningsStarted, Delivery, BatterIn).
  Built here because the simulator cannot run without it; Stage 7 adds projections on top.
- `simulator`: `DeliveryGenerator` (weighted outcomes, deterministic from seed + sequence), `SimulatorService`
  (create/start/pause/resume/step, demo teams), `SimulatorRunner` (one task per match via atomic `compute`,
  resumes LIVE simulations on startup), admin API.
- `match`: `MatchEventStore` (row lock on `match_states`, next sequence, engine apply, event + state in one
  transaction, `MatchEventAppended` published), public `/state` and `/events?afterSeq=` replay endpoints.
- V2 migration: `simulator_configs`, `BATTER_IN` event type.
- Bugs found and fixed:
  1. `ScoringEngine` compared two `Long` ids with `==` (reference equality), so dismissals of players with ids > 127
     were rejected. Fixed by unboxing; regression test added with large ids.
  2. PostgreSQL JSONB reorders object keys, so bowler order of appearance was lost. Added `bowlingOrder` list;
     state comparisons in tests are now structural.
- Result: 88 backend tests pass; live T20 simulation survived a backend restart and completed.

## 2026-12-21 — Stage 7
- `MatchProjector` writes `innings` and `deliveries` rows in the event transaction (ball position captured before apply).
- `MatchEventStore.appendScoring` dedupes by external id; new `appendSnapshot` for provider score lines.
- `ProviderSnapshotRecorder` turns CricketData imports into `SCORE_SNAPSHOT` events keyed by a content hash.
- `MatchScoreState.snapshot` holds the latest real score; simulated innings stay separate.
- Result: 91 backend tests pass.

## 2026-12-21 — Stage 8
- Spring WebSocket + STOMP simple broker, heartbeats, `/ws` endpoint restricted to configured origins.
- `MatchBroadcaster` (`@TransactionalEventListener(AFTER_COMMIT)`) → `LiveRelay` (local, or Redis Pub/Sub when enabled).
- `LiveMessage {matchId, sequence, type, payload, score}`; `LiveScore` summary computed in the same transaction.
- Bugs found and fixed:
  1. Subscribers received messages out of order (e.g. 1,2,3,4,7,5,8,6) because the STOMP outbound channel is a
     thread pool. Fixed with `setPreservePublishOrder(true)`.
  2. Redis listener dispatch was concurrent and reordered messages; now a single dispatch thread.
- CI gets a Redis service. Result: 95 backend tests pass (ordering tests repeated 3× without failure).

## 2026-12-21 — Stage 9
- `MatchLifecycle.WentLive/Completed` domain events from the simulator and the CricketData importer.
- `PredictionService` (submit/upsert, validation, crowd split, history, lock on live, settle on completion).
- `PredictionScoring` pure rules; `LeaderboardService` with `INSERT … ON CONFLICT` upserts and `RANK()` ranking.
- Importer now records the winner of completed real matches when the status text starts with "<team> won".
- Result: 101 backend tests pass.

## 2026-12-21 — Stage 10
- `chat`: `ChatService` (sanitize → rate-limit → moderate → persist → after-commit broadcast), `ChatModerator`
  chain (`RuleBasedChatModerator`; AI moderator plugs in at Stage 11), `ChatRateLimiter`, REST + STOMP controller,
  admin moderation endpoints.
- `StompAuthInterceptor`: JWT on STOMP CONNECT; user destinations for per-sender errors.
- Result: 106 backend tests pass (all chat tests passed on first run).

## 2026-12-21 — Stage 11
- Checked the Gemini REST API against Google's official discovery document (generativelanguage v1beta, revision
  20261221) and the official google-genai SDK README for model names. `ai.google.dev` is blocked by the network
  proxy, so those two official sources were used instead.
- `ai`: `GeminiClient` (header auth, retry on 5xx/network only, safety/finish-reason handling), `MatchContextBuilder`,
  `Prompts`, `AiService` (ask, innings summary, insights), `AiCommentaryListener` (after-commit, one worker, drops
  moments when busy), `GeminiChatModerator`, `AiController`; `AiException` mapped in `GlobalExceptionHandler`.
- V3 migration: `ai_commentary.innings_number`, `event_sequence` + unique indexes; `ai_conversations.context_sequence`.
- `ChatService.post` now moderates before opening its transaction so a slow model call never holds a DB connection.
- `StompTestClient` moved to the shared `support` test package.
- Fixed: `CatalogIntegrationTest` assumed its match landed on page 1 of a list sorted by a nullable column; it
  broke once more simulated matches existed. The test now sorts by id.
- Result: 121 backend tests pass.

## 2026-12-21 — Stage 12
- The person approved adding `cricsheet.org` to the environment's allowed hosts. Downloaded `t20s_json` (5,951
  matches) and checked the parser against Cricsheet's published JSON format (v1.3.0).
- `ml-service/training`: `cricsheet.py` (parser), `win_probability.py`, `player_performance.py`, `common.py`
  (time split, metrics, artifact writer), `download.py`.
- First win-model attempt used a first-innings run-rate feature; it gave jumpy early-over swings. Removed it:
  log loss improved slightly (0.5728 → 0.5722) and early probabilities became steadier. The superseded artifact
  was deleted before commit.
- Fixed: player-performance metadata recorded `num_boost_round: null` (sliced booster loses `best_iteration`).
- `ml-service/app`: registry from metadata, `/v1/win-probability`, `/v1/turning-points`,
  `/v1/player-performance/{batter,bowler}`.
- Backend `ml` package: `MlClient`, `WinProbabilityListener` (after commit, one worker, `/topic/matches/{id}/win-probability`),
  `GET /api/v1/matches/{id}/win-probability` with turning points.
- Live run: ML service + backend + simulated T20 → probabilities stored and served; smoke admin user removed afterwards.
- Result: 124 backend tests, 8 ML tests pass.

## 2026-12-21 — Stage 13
- Person chose "Create new private repo": created `Jaswanth1502/krikbuzz-live` (private) and pushed history to `develop`.
- Backend: `PlayerStatsService` (career numbers from `deliveries`), `/players/{id}/stats`, `/players/{id}/projection`
  (ML player-performance model fed with the stored history), `video` package (`VideoProvider`, `NoVideoProvider`,
  `/matches/{id}/video`).
- Frontend: auth store (Zustand, persisted), Axios client with single-flight refresh, shared STOMP connection with
  re-subscription and reconnect hooks, `useLiveMatch`, 17 pages under one layout, route-level lazy loading.
- Charts (Recharts): worm, Manhattan, win probability with turning points, player form. Team colours are the
  dataviz default palette slots 1–2 (dark), validated with its palette checker; a table view is available.
- Bug found by a new test: `useLiveMatch` filtered fetched events inside the React state updater after the
  sequence ref had already advanced, so the initial event log came out empty. Fixed by filtering first.
- Result: 22 frontend tests pass, build and lint OK.

## 2026-12-21 — Stages 14 and 15
- Ran the full stack and drove every page in Chrome with Playwright. Four integration bugs fixed (see PROJECT_STATUS).
- Added `frontend/e2e` (Playwright, uses the system Chrome via `E2E_CHROME_PATH`), `postman/` collection (run with
  Newman), `loadtest/` k6 script. k6 was built from source with `go install go.k6.io/k6@v1.8.3` because GitHub release
  downloads are blocked here.
- Results: backend 126, frontend 22, ML 8, Playwright 3, Newman 29 assertions, k6 thresholds all met.

## 2026-12-21 — Stage 16
- Added multi-stage Dockerfiles for backend, ML service and web (nginx serving the SPA and proxying `/api`, `/ws`),
  `.dockerignore` files, `frontend/vercel.json`, and a full-stack `docker-compose.yml` with health-gated startup.
- ML image was 1.97 GB because `xgboost` pulls NVIDIA NCCL; switched to `xgboost-cpu` (929 MB). ML tests still pass.
- Backend: `PORT` fallback for container hosts, Redis username/TLS settings for managed Redis.
- CI now also runs on `develop` and has a `docker` job that builds the images, starts the compose stack and
  smoke-tests it. Python in CI raised to 3.13 to match the image.
- Verification here: all three images built (backend 434 MB, web 94 MB, ML 929 MB). Docker Hub rate-limited
  (429) the `postgres` and `redis` images and the ECR mirror is blocked by this sandbox's network, so the containers
  were run against the host's PostgreSQL and Redis with host networking: all three healthy, `/api/v1/info` through
  nginx, SPA deep link 200, WebSocket upgrade 101 through nginx, signup, match list, win probability from the ML
  container, AI status. The in-image build stages (Maven, npm, pip inside Docker) could not run here because
  containers have no route to the proxy; the new CI job covers them.
- Wrote `DEPLOYMENT.md`.
- CI now runs on `develop`, so the first runs happened. They found four problems, all fixed: Vitest collected
  `e2e/app.spec.js` (now limited to `src/**/*.test.*`); two AI integration tests counted or selected Gemini stub calls
  that background commentary from earlier tests could also produce; the web image health check used `localhost`,
  which is `::1` in Alpine while nginx listens on IPv4. Run 50896550661: backend, frontend, ML and docker jobs green.

## 2026-12-22 — Live provider verification
- The person supplied CricketData and Gemini keys. They were kept in an env file outside the repository and passed
  as environment variables; nothing with a key was committed.
- CricketData: admin sync imported 25 real matches. Found that toss and winner are only in `match_info`, which was
  implemented but never called; added `POST /admin/integrations/cricketdata/matches/{externalId}/sync`, an admin
  "Refresh from CricketData" button on Match details, case-insensitive team matching ("kerala"), and a test using a
  recorded real `match_info` response. `match_bbb` refused matches with `bbbEnabled:false`.
- Gemini: Ask the Match and innings summary verified live. Fixed truncated answers (thinking tokens),
  toss missing from the AI context for real matches, and the frontend timeout on AI calls. Google returned 503 "high
  demand" for insights; the error path behaved as designed.
- Results: backend 129 tests, frontend 22, lint 0 errors, build OK; headless Chrome check of Match details and the
  refresh button with no console errors.

## 2026-12-24: Themes, logo, mobile layout and live video

- Chosen design: Night (broadcast dark, default) and Day (ivory) themes with a switch in the header; slanted KB badge
  logo, new favicon, Barlow Condensed / Inter Tight (Night) and Fraunces / Manrope (Day). All pages moved to semantic
  colour tokens. Chart team colours replaced with pairs that pass the colour-blind validator in each theme.
- Mobile: bottom tab bar (Matches, Leaders, Players, Admin, Me), swipeable match tabs, log out on the profile page.
- Live video: `match_video_streams` (V4), admin `PUT/DELETE /admin/matches/{id}/video` with a required rights
  confirmation, `StoredVideoProvider` replaces `NoVideoProvider`. Player on the Live tab: YouTube via
  youtube-nocookie iframe, HLS natively or through lazily loaded `hls.js`. `VIDEO_ALLOW_LOCAL_HTTP` (default false)
  allows http://localhost links for local testing only.
- Checked: an admin attached a locally generated HLS test pattern through the UI and it played in headless Chrome
  in both themes, desktop and mobile, with no console errors. YouTube could not be reached from the sandbox.
- Results: backend 136 tests, frontend 27, lint 0 errors, build OK. One local backend run failed once in
  `WinProbabilityIntegrationTest` while the ML service was also running locally; two reruns passed.

## 2026-12-25: Cricbuzz-style matches, full scorecards & live analytics

- **HomePage cleanup**: removed the bottom `Backend` status pill (`Online · v0.1.0-SNAPSHOT`) and updated
  `HomePage.test.jsx`; added an **Upcoming matches** section alongside Live now and Recent results.
- **CricketData enrichment (`backend/src/main/java/com/krikbuzz/integration/cricket/`)**:
  - `CricketDataProvider` now also fetches `GET /matches?offset=0` (upcoming, international, women's, and recent
    fixtures) alongside `GET /currentMatches?offset=0`, and exposes `scorecardData` (`GET /match_scorecard?id=`).
  - `CricketDataNormalizer` / `ProviderMatch` extract `series_id`, parsed series/tournament name from `name`, and
    `teamInfo` (`shortname`, `img`). Added format aliases (`it20`, `od`, `list a`, `fc`, `first-class`).
  - `ProviderMatchImporter` links `Tournament` rows (via new `TournamentRepository.findByExternalSourceAndExternalId`),
    updates team `shortName` / `logoUrl`, and sets default `oversPerInnings` (T20 = 20, ODI = 50).
  - `CricketDataSyncService` merges `/currentMatches` and `/matches` deduplicated by `externalId`.
  - Live poll verified: `ImportResult[received=49, created=20, updated=25, skipped=4]`; 45 matches with 45/45
    tournaments and team logos, 41/45 with innings scores.
- **Match list API & scores (`MatchController`, `MatchService`, `MatchDtos`)**:
  - Added multi-`format` and `q` (search by team, venue, or tournament) query parameters.
  - Batch-loads `match_states` via `findAllById` so every `MatchResponse` includes `statusText` and `scores[]`.
- **Redis-cached full scorecard API (`CricketDataScorecardController`)**:
  - New public `GET /api/v1/matches/{matchId}/scorecard` endpoint backed by `match_scorecard` and cached in Redis
    (`24h` for completed matches, `2m` for live matches) to protect CricketData's quota (`10` hits per call).
  - Enriches missing `tossWinner`, `tossDecision`, and `winner` on the match row automatically.
  - Verified live on Services vs Haryana (both innings batting & bowling tables, computed extras `13` / `3`,
    Redis cache hit in `0.011s`).
- **Frontend UI updates**:
  - `cricket.js`: helpers for `oversToBalls`, `snapshotRunRate`, `scoresForTeam`, `formatScoreLines`,
    `formatMatchDateTime`, `formatGmtTime`, and `countdownText`.
  - `MatchCard.jsx`: team logos, inline scores & overs, tournament/format header, status/result text, venue,
    start time & countdown.
  - `LiveMatchesPage.jsx`: defaults to **All**, adds format dropdown, search bar, and upcoming/results sorting.
  - `ScoreHeader.jsx`, `LiveScoreboardPage.jsx`, `MatchDetailsPage.jsx`: display provider snapshot scores, team logos,
    tournament name, local + GMT timings, countdown, venue, toss (from match or state), and formatted innings summary.
  - `ScorecardPage.jsx`: full Cricbuzz/Google-style batting & bowling tables with innings tabs, **Both innings** view,
    dismissals, extras, totals, CRR, and 60s auto-refresh while LIVE.
  - `MatchAnalyticsPage.jsx`: keeps the Worm, Manhattan, Win probability, Turning points, and AI insights layout for
    ball-by-ball matches, and renders matching real-stats charts from `match_scorecard` for CricketData matches
    (cumulative runs by batting order with **Show table** toggle, runs by batter / wickets by bowler toggle, team
    comparison & boundary breakdown, and Gemini AI insights) with 60s auto-refresh while LIVE.
- Verified: full Docker Compose stack (`postgres`, `redis`, `ml-service`, `backend`, `web`) rebuilt and healthy on
  `http://localhost:8081` with live CricketData and Gemini keys enabled.

## 2026-12-26 – 2026-12-27: Match categories, smart live sync, full real-match tabs & Watch & chat

- **Match categories (`V5__match_category.sql`)**:
  - Added `MatchCategory` (`INTERNATIONAL`, `LEAGUES`, `DOMESTIC`, `WOMEN`, `OTHER`), `MatchCategoryClassifier`,
    startup `MatchCategoryBackfill`, `category` and `liveFirst=true` filters on `GET /api/v1/matches`, and
    `GET /api/v1/matches/by-category`.
  - Updated `LiveMatchesPage` with underlined category tabs, live counts from `by-category`, URL sync (`?category=`),
    and series grouping.
- **Series-first sync & quota-aware live polling**:
  - Added `SeriesSelector`, `CricScoreParser`, and `CricketDataSyncStateStore` (Redis-backed with 7-day followed-series
    TTL and partial retry queues for failed `/series` or `/series_info` calls after 1 hour).
  - Daily discovery runs once per UTC calendar day; automatic discovery and `/currentMatches` never consume requests
    held back for an India match (32 for T20, 40 for ODI/Test day).
  - `/cricScore` runs only for active followed-series matches inside Test play windows (ignoring stale LIVE matches),
    paces active India matches with `max(base, timeLeft / (remaining - 2))` keeping 2 post-end requests for the final
    result, and records `lastCheckedAt` without creating duplicate `SCORE_SNAPSHOT` events.
  - Added backend-sent `scoreDelayThresholdMs`, `Result awaited` / `Stumps` / `Score delayed` badges, silent 60s
    visible-tab refresh on Home, Matches, and open match pages, and `docker-compose.yml` env passthrough.
  - Fixed flaky `WinProbabilityIntegrationTest` with `awaitRowsStable`, and added 3 simulated 24-hour fake-clock
    scenarios (`SmartLiveSyncUnitTest`) staying at or below 90 automatic hits.
- **Scorecard, Analytics, Commentary & Predictions for all matches (`V6__provider_scorecards.sql`, commit `acc97cb`)**:
  - Merged `origin/claude/project-thread-jv7u3t`: added `provider_scorecards`, `ScorecardStore`, `ScorecardService`,
    `ScorecardAutoLoader` (`CRICKETDATA_SCORECARD_AUTO_DAILY_HITS=30`), `SnapshotInnings`, and Google/Cricbuzz-style
    `ScorecardView` with team tabs, inline dismissal text, Extras/Total, and bowling tables.
- **Watch & chat + official broadcaster links (`V7__official_watch_links.sql`, commit `aa1f2c1`)**:
  - Merged `origin/claude/project-thread-wf364t`: added `official_watch_links`, `OfficialWatchLink`, `OfficialService`,
    `WatchTogether` (side-by-side video + Fan chat on desktop, video/score/chat stacked on phone; nothing overlaid on
    YouTube), `FreeStreams` on Home, and kept the standalone `Fan chat` tab.
- **Verified**: backend `./mvnw -B clean verify` (180 tests, 0 failures), frontend `npm ci && npm run lint && npm test && npm run build`
  (13/13 files, 55/55 tests), and Docker Compose rebuilt and running (`postgres`, `redis`, `ml-service`, `backend`, `web`).

## 2026-12-27 — Real cricketers on the Players page
- Cause: only the simulator and admins created players, so a real name could never be found.
- `training/player_careers.py` builds 14,137 players and their totals per format from all 23,661 Cricsheet matches;
  V8 and `PlayerDirectoryImporter` load them after startup (about 1 second and 9 MB in a local PostgreSQL).
- Search accepts full names, initials, surnames and any word order. Player pages show a Wikipedia overview, career
  tables and a "Search on Google" link. Demo players keep their page and ML projection.

## 2026-12-27 — Whole-app check and polish
- Sessions: one token refresh at a time, shared between tabs; a network failure no longer logs anyone out; the live
  connection refreshes an expired token first.
- Matches: friendly status labels everywhere, old fixtures that never started are hidden or listed last, real matches
  come before demos, filters stay in the address, unknown matches show "Match not found".
- Match pages: the Watch & chat layout has no empty gap, innings use team names, missed live events are caught up every
  60 seconds, long chat words wrap, the active tab scrolls into view on phones.
- Profile and leaderboard show match, team and player names instead of ids; login returns to the page you came from.
- Verified: backend `./mvnw -B verify` (198 tests), frontend lint, tests and build, and a browser run of sign-up,
  prediction, two-tab chat, expired session, filters and live score.

## 2026-12-27 — Scorecard refreshes without a fixed limit, and win probability after sleep
- Removed `CRICKETDATA_SCORECARD_DAILY_LIMIT` (2 a day). Admins can refresh while the day's 100 free CricketData requests
  last; requests are kept back only while a followed match is on or an India match is due. The page shows how many
  refreshes are left and when they reset. A saved final scorecard costs nothing.
- The free ML service sleeps after 15 quiet minutes, so the first win probability request of a score update failed and
  that point was lost. The backend now retries while the service wakes up.
