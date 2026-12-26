# Project status

_Last updated: 2026-12-27_

| Stage | Name | Status |
|---|---|---|
| 0 | Inspect repository | ✅ Done (greenfield, see docs/STAGE0_REPORT.md) |
| 1 | Architecture and development environment | ✅ Done |
| 2 | Backend foundation and database | ✅ Done |
| 3 | Authentication and authorization | ✅ Done |
| 4 | Teams, players and match management | ✅ Done |
| 5 | CricketData integration | ✅ Done · verified live 2026-12-22 |
| 6 | Demo simulator (includes the pure scoring engine) | ✅ Done |
| 7 | Scoring engine and event persistence | ✅ Done |
| 8 | WebSocket real-time system | ✅ Done |
| 9 | Prediction and leaderboard | ✅ Done |
| 10 | Fan chat | ✅ Done |
| 11 | Gemini integration | ✅ Done · verified live 2026-12-22 |
| 12 | ML service | ✅ Done |
| 13 | Frontend pages | ✅ Done |
| 14 | Frontend–backend integration | ✅ Done |
| 15 | Integration testing and debugging | ✅ Done |
| 16 | Docker and deployment | ✅ Done |

## Stage 1 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Backend `./mvnw verify` | ✅ 2 tests pass (`/api/v1/info`, `/actuator/health`) |
| Frontend `npm test` / `build` / `lint` | ✅ 2 tests pass, build OK, lint clean |
| ML service `pytest` | ✅ 2 tests pass |
| `docker compose config` | ✅ valid |
| `docker compose up` | ⚠️ not run: no Docker daemon in the build container. Postgres 16 and Redis 7 verified natively instead. |
| CI workflow | ⚠️ written, not yet run (no GitHub repository yet) |

## Stage 2 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Flyway V1 applies on empty PostgreSQL 16 | ✅ 18 tables + history, at startup and in tests |
| Hibernate `ddl-auto=validate` against Flyway schema | ✅ context starts, so all 18 mappings match |
| Constraints (FK, unique, check) enforced | ✅ 10 integration tests on real PostgreSQL |
| Error responses (RFC 7807 problem JSON) | ✅ 4 tests |
| Backend `./mvnw verify` | ✅ 16 tests, 0 failures |
| Backend starts and connects to PostgreSQL | ✅ `/actuator/health` UP with DB |

## Stage 3 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Register, login (username or email), refresh, logout | ✅ integration tests + live smoke test |
| Passwords stored with bcrypt; refresh tokens stored as SHA-256 hashes only | ✅ |
| Refresh rotation; reuse of a rotated token revokes all of the user's tokens | ✅ test |
| `/api/v1/users/me` needs a token (401 without), `/api/v1/admin/**` needs ADMIN (403 for USER) | ✅ tests + live |
| Tampered JWT rejected | ✅ test |
| Startup refuses a missing/short `JWT_SECRET` | ✅ unit test + live check |
| Backend `./mvnw verify` | ✅ 27 tests, 0 failures |

## Stage 4 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| CRUD for teams, players, tournaments; create/edit/delete for matches | ✅ integration tests |
| Reads public, writes ADMIN-only (401 anonymous, 403 USER) | ✅ |
| Format rules: T20=20, ODI=50, TEST unlimited, CUSTOM 1–50 overs | ✅ unit tests |
| A team cannot play itself; unknown team/tournament → 404 | ✅ |
| Manually created matches are always SIMULATED; imported matches are read-only | ✅ |
| Only SCHEDULED matches can be edited or deleted (409 otherwise) | ✅ |
| Teams with players or matches cannot be deleted (409) | ✅ |
| Match list filters by status (multi) and source | ✅ |
| Backend `./mvnw verify` | ✅ 37 tests, 0 failures |

## Stage 5 acceptance (verified 2026-12-21, offline)

| Check | Result |
|---|---|
| Configurable adapter (`CricketProvider` → `CricketDataProvider`), disabled without `CRICKETDATA_API_KEY` | ✅ |
| Timeouts (connect 3s, read 8s) and retries with backoff for timeouts/5xx only | ✅ stub-server tests |
| Invalid key and HTTP 429 are not retried | ✅ |
| Daily budget persisted in `api_usage` with atomic SQL reservation; automatic polling keeps 10 calls in reserve | ✅ |
| Provider `hitsToday/hitsLimit` recorded | ✅ |
| One central poller + TTL cache: requests do not scale with users | ✅ cache test |
| Normalization to `ProviderMatch`; missing fields stay null; status changes only on provider evidence | ✅ unit tests |
| External ID mapping and idempotent import of teams and matches (`source=CRICKETDATA`) | ✅ |
| API key never appears in errors or logs | ✅ asserted in tests |
| Admin status + manual sync endpoints | ✅ |
| Base URL + envelope against live api.cricapi.com | ✅ reachable; a dummy key returns HTTP 200 `{status:"failure", reason:"Subscription invalid"}`, now classified as AUTH_FAILED |
| **Live data with a real key** | ❌ waiting for CricketData registration |
| Backend `./mvnw verify` | ✅ 54 tests, 0 failures |

Test fixtures are synthetic, shaped after the published schema, and labelled as such (`src/test/resources/cricketdata/README.md`).

## Stage 6 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Demo teams, match creation with XIs, seed and speed | ✅ |
| Generator separate from scoring (generator proposes, engine validates/applies) | ✅ |
| Runs, boundaries, wickets (8 types), wides, no-balls, free hits, byes, leg byes | ✅ 28 rule tests |
| Legal-ball counting, over progression, strike rotation, bowler limits, no consecutive overs | ✅ |
| Batter and bowler statistics, fall of wickets | ✅ |
| Innings transition, target, result by runs / wickets / tie | ✅ |
| Start, pause, resume, manual step; duplicate start refused (409) | ✅ |
| No duplicate tasks under 8 concurrent starts | ✅ test |
| Every event persisted with contiguous sequence numbers under a row lock | ✅ |
| Replaying the stored events reproduces the stored state exactly | ✅ test |
| Same seed ⇒ same match; 12 different seeds all complete validly | ✅ |
| Live run across a backend restart: resumed once, completed, 117 events with 117 distinct sequences | ✅ smoke test |
| Backend `./mvnw verify` | ✅ 88 tests, 0 failures |

## Stage 7 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Canonical `MatchEvent` used by simulator (DELIVERY etc.) and CricketData (SCORE_SNAPSHOT) | ✅ |
| Validation through the engine; invalid event rolls back event, state and projections | ✅ test |
| Sequence numbers gap-free per match; replay endpoint | ✅ (Stage 6 tests) |
| Duplicate detection by (match, source, external id); unchanged provider score stored once | ✅ tests |
| Event + state + innings/delivery rows written in one transaction | ✅ |
| Projections agree with state: runs, wickets, legal balls, extras, deliveries per event | ✅ test |
| Real snapshots kept in `state.snapshot`, never mixed into simulated innings | ✅ test |
| Backend `./mvnw verify` | ✅ 91 tests, 0 failures |

## Stage 8 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| STOMP over WebSocket at `/ws`, topic `/topic/matches/{id}` | ✅ real client tests |
| Score, delivery and status events with a compact live score | ✅ |
| Broadcast only after commit; rolled-back events never sent | ✅ test |
| Messages arrive in sequence order | ✅ (bug found and fixed, see log) |
| Reconnect: missed events via `/events?afterSeq=`, live stream continues without gap | ✅ test |
| One backend poller/simulator feeds all subscribers (no per-user provider calls) | ✅ by design |
| Optional Redis Pub/Sub relay for multiple instances (`REALTIME_REDIS_RELAY=true`) | ✅ test against local Redis |
| Backend `./mvnw verify` | ✅ 95 tests, 0 failures |

`/topic/matches/{id}/chat` is added with fan chat in Stage 10; AI commentary and win probability messages in Stages 11–12.

## Stage 9 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Submit/change predictions (winner, top scorer, top wicket-taker, first-innings score) while SCHEDULED | ✅ |
| Validation (team in match, player in XI, score 0–600); login required | ✅ |
| Locking: all OPEN predictions LOCKED in the same transaction the match goes LIVE; later submits 409 | ✅ |
| Settlement at completion (WON/LOST/VOID + points) in the completion transaction | ✅ |
| Leaderboards: global, per match, per tournament; atomic upsert; competition ranking; caller's own rank | ✅ |
| Real matches: winner prediction only; winner taken from "<team> won …" status text, otherwise void | ✅ |
| Crowd split for match winner, personal history | ✅ |
| Backend `./mvnw verify` | ✅ 101 tests, 0 failures |

## Stage 10 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Post via REST or STOMP `SEND /app/matches/{id}/chat`; broadcast on `/topic/matches/{id}/chat` after commit | ✅ real client tests |
| Login required to send (JWT on STOMP CONNECT); invalid token refused; anonymous gets error on `/user/queue/errors` | ✅ |
| History (newest first, `before` cursor), only visible messages | ✅ |
| Rules: no links, floods, shouting, empty, > 500 chars; blocklist flags for review | ✅ |
| Rate limit 5 messages / 10 s per user → 429 | ✅ |
| Admin: flagged queue, approve (broadcast), hide (REMOVED event) | ✅ |
| Backend `./mvnw verify` | ✅ 106 tests, 0 failures |

## Pending / blockers

- Repository: `Jaswanth1502/krikbuzz-live`, branch `develop`; CI green on all four jobs (run 50896550661).
- Live provider status (2026-12-25): CricketData polling, `match_scorecard` (Redis-cached), Gemini AI commentary,
  moderation, and Docker Compose stack all running live locally. 45 matches imported (40 completed, 5 upcoming) with
  tournaments, team logos, and scores.
- Ball-by-ball: CricketData's `match_bbb` endpoint exists but refused every match on the current list
  (`bbbEnabled:false`, "Not able to get BBB"). Real matches use `match_scorecard` for full batting/bowling tables and
  real-stats analytics, and `SCORE_SNAPSHOT` events for live score updates (TD-5).

## Known bugs

None open.

## Stage 11 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Request shape matches Google's published `generateContent` schema (discovery doc rev 20261221) | ✅ `GeminiClientTest` asserts path, `systemInstruction`, `contents`, `generationConfig` |
| API key only in the `x-goog-api-key` header, never in URL, logs or error messages | ✅ tested |
| Ask the Match answers only from stored match data (scorecard, names, FOW, recent balls, data source label) | ✅ prompt contents asserted; conversation stored with `contextSequence` and model |
| Simulated matches are labelled SIMULATED to the model and in the response | ✅ |
| AI commentary for wickets, boundaries and over ends, after commit, broadcast on `/topic/matches/{id}/ai` | ✅ STOMP test |
| Innings summary generated once, then served from the database | ✅ |
| Insights reused until 12 more events | ✅ |
| AI moderation runs after rules, can only FLAG, fails open, runs outside the DB transaction | ✅ |
| Upstream errors map to 503 / 429 / 422 / 502 problem responses | ✅ |
| Without `GEMINI_API_KEY` the app runs and AI endpoints return 503 | ✅ `AiNotConfiguredIntegrationTest` |
| Full backend suite | ✅ 121 tests (one pre-existing test made order-independent, see log) |
| Live call to Gemini | ⚠️ not run: no API key. All tests use a local stub that mimics the documented response shape. |

## Stage 12 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Real data: Cricsheet `t20s_json` (5,951 international T20s), format checked against cricsheet.org/format/json | ✅ |
| Win probability trained and evaluated on a later held-out period against baselines | ✅ chase log loss 0.307 vs 0.696 prior; see `ml-service/evaluation/MODEL_REPORT.md` |
| Player performance (batter runs, bowler wickets) trained and evaluated against career-mean and global-mean baselines | ✅ modest gains, reported as is |
| Turning points | ✅ derived from win probability, reported as `evaluated: false` (no separate model) |
| Versioned artifacts with dataset hash, split, params, metrics and limitations | ✅ `ml-service/models/<name>/<version>/metadata.json` |
| ML service endpoints and refusal of unsupported input (non-20-over → 422) | ✅ 8 pytest tests |
| Backend stores and broadcasts win probability after each committed T20 delivery | ✅ integration test + live run: real model, simulated T20, 221 points, final 1.0 for the winner |
| Full backend suite | ✅ 124 tests |

## Stage 13 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| 17 required pages, all calling real endpoints (no static mock screens) | ✅ Home, Matches, Match details, Live scoreboard, Scorecard, Commentary, Predictions, Leaderboard, Ask the Match, Fan chat, Analytics, Players + Player stats, Profile, Login, Signup, Admin dashboard, Simulator admin |
| Loading, error and empty states | ✅ shared `AsyncBlock` / `ErrorState` / `EmptyState` |
| Simulated vs real data always labelled | ✅ `SourcePill` on cards and match header; AI answers and the commentary page say when data is simulated |
| Live updates with gap detection and reconnect replay | ✅ `useLiveMatch` + `liveSocket` (tested) |
| Token refresh with a single shared refresh call | ✅ tested |
| Video | ✅ player on the Live tab for an admin-attached licensed stream (YouTube Live or HLS); clear message when none. HLS playback checked in headless Chrome with a local test pattern; YouTube embeds could not be loaded from the test sandbox |
| Look and feel | ✅ Night (default) and Day themes with a switch, KB badge logo and favicon, mobile bottom tab bar |
| `npm test` / `build` / `lint` | ✅ 22 tests · build OK (route-level code splitting) · lint: 0 errors, 4 React-hooks style warnings |
| Backend additions | ✅ player stats (checked equal to the scorecard for every player of a full T20), ML projection, licensed video links (V4) |

## Stage 14 acceptance (verified 2026-12-21)

The whole stack ran together: Vite dev server, then the Spring Boot jar on the dev database, then the ML service. Every page was
opened in real Chrome (Playwright), with screenshots checked by eye.

| Check | Result |
|---|---|
| REST through the Vite proxy, STOMP over `/ws` through the proxy | ✅ |
| Live score, scorecard, commentary, charts, win probability update during a simulated T20 | ✅ after fixes below |
| Prediction made, locked at start, settled at the end; leaderboard updated | ✅ |
| Browser console | ✅ no errors on any page |

Bugs found and fixed: the scoreboard state reload used a debounce that never fired when balls came faster than
400 ms (now a throttle); Recharts animations restarted on every ball so lines never drew (animations off for live
charts); chat and Ask pages scrolled the whole page instead of the message box; missing favicon (404).

## Stage 15 acceptance (verified 2026-12-21)

| Suite | Result |
|---|---|
| Backend JUnit 5 / Mockito / Spring integration (real PostgreSQL) | ✅ 126 tests |
| Frontend Vitest + React Testing Library | ✅ 22 tests |
| ML service pytest | ✅ 8 tests |
| Playwright end-to-end on the running stack | ✅ 3 tests (guards; live match across all tabs and two-user chat; prediction lock, settle and leaderboard) |
| Postman / Newman contract smoke | ✅ 20 requests, 29 assertions |
| k6 load (50 HTTP readers + 50 WebSocket followers) | ✅ p95 ≤ 40 ms, 0 errors; see `loadtest/RESULTS.md` |

## Stage 16 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Dockerfiles for backend, ML service, web; `.dockerignore`s; `vercel.json` | ✅ |
| Images build | ✅ backend 434 MB, web 94 MB, ML 929 MB (build stages fed from host-built artifacts, see below) |
| Containers start healthy and work together | ✅ against host PostgreSQL/Redis: API via nginx, SPA deep link, WebSocket 101, signup, win probability from the ML container |
| `docker compose up` of the full stack | ✅ in GitHub Actions (`docker` job: build, `up --wait`, smoke through the web container). Not possible in this sandbox: Docker Hub 429 and a blocked mirror |
| In-image build stages (Maven/npm/pip inside Docker) | ✅ in GitHub Actions |
| First CI runs | ✅ after fixes: Vitest was also collecting the Playwright spec; two AI tests could pick up background commentary calls to the Gemini stub; web health check used `localhost` (IPv6 `::1` in Alpine) |
| CI workflow valid; compose config valid | ✅ (`docker compose config`, YAML parse) |
| Deployment documented | ✅ `DEPLOYMENT.md` |

## Final acceptance criteria

| # | Criterion | Status | Evidence |
|---|---|---|---|
| 1 | Frontend starts | ✅ | Vite dev server and nginx image both served the app |
| 2 | Backend starts | ✅ | Host JVM and Docker image, health UP |
| 3 | PostgreSQL connects | ✅ | Flyway V1–V3 applied, Hibernate validate passes |
| 4 | Authentication works | ✅ | AuthIntegrationTest (10), Playwright guards, signup through nginx |
| 5 | Demo matches can be created | ✅ | SimulatorIntegrationTest, admin UI in Playwright |
| 6 | Simulator generates valid events | ✅ | ScoringEngineTest (28), SimulatorIntegrationTest |
| 7 | Scores update correctly | ✅ | Engine tests; scorecard equals career stats test |
| 8 | WebSocket broadcasts events | ✅ | LiveUpdatesIntegrationTest, RedisRelayIntegrationTest, k6 150 WS sessions |
| 9 | Events are persisted | ✅ | EventPipelineIntegrationTest |
| 10 | Reconnect and replay work | ✅ | `afterSeq` replay tests, `useLiveMatch` test |
| 11 | CricketData tested when credentials are available | ✅ | Live 2026-12-22: sync imported 25 real matches, one-match refresh via `match_info` set toss and winner correctly, key never logged; test fixture recorded from a real response |
| 12 | Predictions submit and lock | ✅ | PredictionIntegrationTest, Playwright |
| 13 | Leaderboard calculations work | ✅ | PredictionScoringTest, Playwright |
| 14 | Gemini works with proper error handling | ✅ | Live 2026-12-22: Ask the Match on a real match (grounded, correct toss and result), innings summary on a demo match (all figures match the scorecard); Google 503 "high demand" surfaced as 502 `TRANSIENT` |
| 15 | ML service returns evaluated predictions | ✅ | Models trained and tested on held-out 2025+ matches, see `ml-service/evaluation/MODEL_REPORT.md` |
| 16 | Frontend integrated with backend endpoints | ✅ | All 17 pages driven in Chrome, Playwright 3, Newman 20 requests |
| 17 | Automated tests pass | ✅ | Backend 126, frontend 22, ML 8, Playwright 3, Newman 29 assertions, k6 thresholds; GitHub Actions green |
| 18 | Deployment configuration documented | ✅ | `DEPLOYMENT.md`, `docker-compose.yml`, CI `docker` job |

### External dependencies blocking final production verification

1. **Hosting accounts** (Vercel, container host, managed PostgreSQL/Redis): no production deployment has been made.

## Live provider verification (2026-12-22, real keys from environment variables only)

| Check | Result |
|---|---|
| CricketData `currentMatches` through the admin sync | ✅ 25 real matches (ODI and T20) imported, 0 skipped; score lines stored as snapshots |
| CricketData `match_info` through the new one-match refresh | ✅ toss (provider sent "kerala" in lower case) and winner set; shown on Match details |
| API key never in logs or committed files | ✅ checked `grep` on the backend log; the provider echoes `apikey` in responses, the recorded fixture has it removed |
| CricketData `match_bbb` | ⚠️ exists, but answered "Not able to get BBB" for a match with `bbbEnabled:false` (all current ones) |
| Gemini Ask the Match on a real match | ✅ correct, grounded answer (toss, result, says ball-by-ball detail is unavailable) |
| Gemini innings summary on a demo match | ✅ every figure checked against the stored scorecard |
| Gemini insights | ⚠️ Google returned 503 "model is experiencing high demand" on three attempts; the API returned 502 `aiError: TRANSIENT` as designed |
| Gemini latency | 5 s to 130 s for the same model on the same day; read timeout now 60 s (configurable), frontend waits 150 s for AI calls |

Bugs found with the real APIs and fixed: answers were cut off because Gemini 3 thinking tokens count against
`maxOutputTokens` (now `thinkingLevel: low` plus 1,024 tokens headroom, and a cut-off reply ends on its last full
sentence); toss and winner were never imported because only `match_info` has them and nothing called it; the AI
context ignored the toss of real matches; the frontend's 15 s timeout cancelled AI requests the backend later
completed.

## Recent milestones on `feature/smart-live-sync` (2026-12-26 – 2026-12-27)

| Area | Status | Evidence |
|---|---|---|
| Match categories (International, Leagues, Domestic, Women, Other) | ✅ Done | Flyway V5 (`matches.category`), `MatchCategoryClassifier`, `GET /api/v1/matches/by-category`, `liveFirst=true`, tabbed `LiveMatchesPage` |
| Series-first CricketData sync & smart live polling | ✅ Done | Daily UTC discovery (`followed_series` 7d TTL, partial retries after 1h), `/cricScore` live-only gating, Test play windows, dynamic India holdback/pacing (32 T20 / 40 ODI-Test, 2 post-end), `lastCheckedAt`, `"Stumps"` / `"Result awaited"` / `"Score delayed"`, 3-scenario 24h fake-clock tests (≤ 90 auto hits) |
| Persisted scorecards, analytics, commentary & predictions for real matches | ✅ Done | Flyway V6 (`provider_scorecards`), `ScorecardAutoLoader` (`CRICKETDATA_SCORECARD_AUTO_DAILY_HITS=30`), `ScorecardView` (Google/Cricbuzz layout), real-match `SnapshotInnings`, `WinProbabilityListener` |
| Watch & chat + official broadcaster links | ✅ Done | Flyway V7 (`official_watch_links`), `WatchTogether` (side-by-side video & Fan chat on desktop, stacked on phone), `FreeStreams` on Home, per-series HTTPS broadcaster links |
| Latest verification | ✅ Passed | Backend `./mvnw -B clean verify`: **180 tests, 0 failures**; Frontend `npm ci`, `lint`, `test`, `build`: **13/13 files (55/55 tests)**; Docker Compose stack rebuilt (`postgres`, `redis`, `ml-service`, `backend`, `web`) |
