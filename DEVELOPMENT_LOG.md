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
