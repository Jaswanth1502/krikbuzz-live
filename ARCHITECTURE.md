# Architecture

## Overview

```
React (Vite, Zustand, STOMP)
   │ REST /api/v1 (JWT)     │ WebSocket /ws (STOMP)
   ▼                        ▼
Spring Boot modular monolith (Java 21)
   provider adapters ──► MatchEvent pipeline ──► ScoringEngine ──► persist ──► after-commit publish
   (simulator, CricketData, mock)
   │ JPA + Flyway            │ cache, rate-limit counters, Pub/Sub
   ▼                         ▼
PostgreSQL                 Redis
   │
   └──► ML service (FastAPI): win probability, player performance, turning points
```

## Backend packages (`com.krikbuzz`)

auth, user, match, team, player, tournament, innings, delivery, scoring, integration.cricket, simulator,
prediction, leaderboard, chat, ai, websocket, admin, video, common, config.

Rules:
- `scoring` is a pure engine (no Spring, no I/O): `apply(MatchState, DeliveryEvent) -> MatchState`.
- `simulator` only *generates* deliveries; it never computes scores.
- `integration.cricket` turns CricketData snapshots into canonical `MatchEvent`s.
- All events flow through one pipeline: normalize → validate → dedupe (source, externalId, sequence) →
  apply → persist event + state in one transaction → publish to `/topic/matches/{id}` after commit.
- Clients reconnect with `lastSequence` and replay via `GET /api/v1/matches/{id}/events?afterSeq=`.
- `Match.source` is `SIMULATED` or `CRICKETDATA` and is always shown to the user.

## Frontend (`frontend/src`)

components, pages, layouts, services (Axios), hooks, store (Zustand), context, routes, utils, assets.

## ML service (`ml-service`)

app (FastAPI), models (versioned artifacts), training, datasets (Cricsheet), evaluation, tests.
Every model reports `trained` and `evaluated`; nothing is presented as evaluated until it is.

## Deployment

Three images (`backend/`, `ml-service/`, `frontend/` nginx) plus managed PostgreSQL and Redis. The frontend can also
be a static Vercel deployment talking to the backend over `VITE_API_BASE_URL` / `VITE_WS_URL`. With more than one
backend instance, the Redis relay fans live events out across instances. Details: `DEPLOYMENT.md`.

## Stages

0 Inspect · 1 Environment · 2 Backend + DB · 3 Auth · 4 Teams/players/matches · 5 CricketData · 6 Simulator ·
7 Scoring + events · 8 WebSocket · 9 Predictions + leaderboard · 10 Chat · 11 Gemini · 12 ML ·
13 Frontend pages · 14 Integration · 15 Testing · 16 Docker + deployment.
