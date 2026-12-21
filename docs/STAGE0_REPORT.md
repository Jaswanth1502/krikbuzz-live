# Krikbuzz Live — Stage 0 Report

_Date: 2026-12-21 · Status: Stage 0 complete, Stage 1 blocked on repository choice_

## 1. Current repository structure

**There is no repository.** This session has no GitHub account linked and no repository attached; the working directory is empty and is not a git repo. No existing Krikbuzz code was inspected, because none is available here. Everything below is a greenfield plan.

## 2. Tooling available in the build container (verified)

| Tool | Version | Notes |
|---|---|---|
| Java | OpenJDK 21.0.13 | matches the required Java 21 |
| Maven | installed | Spring Boot 3.x builds |
| Node.js | 22.23 | Vite + React |
| Python | 3.13 | FastAPI / scikit-learn / XGBoost |
| PostgreSQL | 16.15 | can run locally for integration tests |
| Redis | 7.0.15 | local Pub/Sub + cache tests |
| Docker | 29.9 | Compose for the full stack |

Network: Maven Central, npm and PyPI are reachable. CricketData's API host (`api.cricapi.com`) is **not** on the container's network allowlist, so live calls from here will need the host allowed later (Stage 5).

## 3. Existing implementation / bugs

None — no code exists yet.

## 4. Missing modules

All of them: backend, frontend, ML service, Docker/CI, documentation.

## 5. CricketData API — what was verified

Sources: [cricketdata.org getting started](https://cricketdata.org/how-to-get-started-with-cricket-data/), [cricketdata.org FAQ](https://cricketdata.org/some-frequently-asked-questions-about-the-cricket-data-api-and-cricapi/), [Live score API page](https://cricketdata.org/cricket-live-score-api/), and the OpenAPI descriptions catalogued at [apis.io/cricapi](https://apis.io/providers/cricapi/) (third-party catalogue; to be re-checked against the dashboard docs after registration).

| Item | Finding | Confidence |
|---|---|---|
| Base URL | `https://api.cricapi.com/v1` | apis.io spec; confirm after signup |
| Auth | `apikey` query parameter (GUID) | apis.io spec |
| Match list | `GET /matches`, `GET /currentMatches` (`offset`, page size 25) | apis.io spec |
| Match details | `GET /match_info?id=` | apis.io spec |
| Series / players | `GET /series_info?id=`, `GET /players_info?id=` | apis.io spec |
| Scorecard | `GET /match_scorecard?id=` (fantasy family, only when `fantasyEnabled=true`, may cost extra credits) | apis.io spec |
| Squad | `GET /match_squad?id=` (fantasy family) | apis.io spec |
| Ball-by-ball | Official site says a ball-by-ball API exists; **exact path not verified** | unverified |
| Envelope | `{status: success|failure, data, info:{hitsToday, hitsLimit, credits, server, offsetRows, totalRows, queryTime}}`; bad key → `{status:"failure", reason:"Invalid API Key"}` | apis.io spec |
| Free plan | 100 hits/day, daily quota (not hourly), playground calls count, all features available on free tier | official site |

**Design consequence:** 100 hits/day is roughly one call every 15 minutes across the whole day. Real matches must be polled centrally by a scheduler with a hit budget (e.g. 1 `currentMatches` call per ~10 min only while a tracked match is live, `match_info` on demand, cached in Redis), with `hitsToday/hitsLimit` read from every response and persisted. Ball-by-ball at this quota is not realistic, so real matches will be **score-snapshot driven** (diffing successive snapshots into canonical events), while the simulator is **delivery driven**. Both emit the same `MatchEvent`.

## 6. Recommended architecture

```
React (Vite, Zustand, STOMP client)
        │ REST (Axios, JWT)   │ WebSocket/STOMP
        ▼                     ▼
Spring Boot 3 modular monolith (Java 21)
  auth · user · team · player · tournament · match · innings · delivery
  scoring (pure engine) ◄── MatchEvent pipeline ◄── provider adapters
                                                     ├─ simulator (generator)
                                                     ├─ integration.cricket (CricketData)
                                                     └─ mock provider (tests)
  prediction · leaderboard · chat · ai (Gemini) · websocket · admin
        │ JPA/Flyway        │ cache, rate-limit counters, Pub/Sub
        ▼                   ▼
   PostgreSQL            Redis
        │
        └── HTTP ──► ML service (FastAPI): win prob, player perf, turning points
```

Key principles:
- **One event pipeline.** `ProviderAdapter → Normalizer → Validator → (dedupe by provider+externalId+seq) → ScoringEngine.apply → persist MatchEvent + MatchState in one transaction → after-commit publish to STOMP`. Persist before broadcast.
- **Pure scoring engine.** `ScoringEngine.apply(MatchState, DeliveryEvent) → MatchState` with no Spring dependencies, so cricket rules (wides, no-balls, free hits, legal-ball counting, over end strike swap, innings close, target, result) are unit-tested exhaustively.
- **Generator separate from scorer.** The simulator only *proposes* deliveries (weighted outcome model); the engine decides what they mean.
- **Single runner per match.** Simulator tasks are keyed by matchId in a registry backed by a DB `status` + optimistic lock (and a Redis lock when multi-instance) so start/resume cannot spawn duplicates.
- **Reconnect/replay.** Every event has a per-match monotonic `sequence`; clients send `lastSeq` and call `GET /api/matches/{id}/events?afterSeq=` to fill gaps.
- **Source separation.** `Match.source ∈ {SIMULATED, CRICKETDATA}` is shown in the UI and never mixed.
- **Video:** `VideoProvider` interface with a `NoVideoProvider` placeholder only.
- **ML placeholders labelled.** Until Cricsheet-based models are trained and evaluated, the ML service returns `model_version: "baseline-heuristic"` with `evaluated: false`.

## 7. Stage-by-stage plan

| Stage | Deliverable | Verified by |
|---|---|---|
| 1 | Monorepo layout (`backend/`, `frontend/`, `ml-service/`, `docs/`), Maven + Vite + FastAPI skeletons, `docker-compose.yml` (Postgres, Redis), `.env.example`, CI workflow, the 7 docs | all three build; CI green; compose services healthy |
| 2 | Spring Boot foundation, Flyway V1 schema for all 17 entities, indexes/FKs/uniques, error handling, health | Testcontainers/real Postgres migration test |
| 3 | JWT auth, refresh tokens, roles USER/ADMIN | MockMvc + integration tests |
| 4 | Teams, players, tournaments, match CRUD | REST tests |
| 5 | CricketData adapter (timeouts, retry, budget/rate limiter, Redis cache, ID mapping, usage tracking) + mock provider | WireMock tests; live test once key exists |
| 6 | Simulator: create/configure/start/pause/resume/replay | unit + duplicate-task tests |
| 7 | Scoring engine + event persistence + dedupe | rule edge-case suite |
| 8 | STOMP topics, after-commit publish, replay endpoint | WebSocket client integration test |
| 9 | Predictions with lock time, scoring, leaderboard | tests on lock and ranking |
| 10 | Fan chat with rate limit + moderation hook | WebSocket tests |
| 11 | Gemini: Ask the Match, commentary, summaries, moderation, grounded in stored state | mocked client tests; live once key exists |
| 12 | ML service: Cricsheet ingestion, features, training, evaluation, versioned models | pytest + real metrics report |
| 13 | 17 frontend pages, dark green theme | Vitest/RTL |
| 14 | Frontend ↔ backend wiring | Playwright E2E |
| 15 | Integration testing, k6 load, Postman collection | reports in docs |
| 16 | Dockerfiles, compose prod profile, deployment docs (Vercel + backend host + managed Postgres + ML host) | compose up end-to-end |

## 8. External dependencies that need you

1. **A GitHub repository** (blocking: code otherwise lives only in a temporary container).
2. CricketData registration + API key (Stage 5 live verification; also needs `api.cricapi.com` allowed in the environment's network settings).
3. Gemini API key (Stage 11 live verification).
4. Hosting accounts for deployment (Stage 16).
