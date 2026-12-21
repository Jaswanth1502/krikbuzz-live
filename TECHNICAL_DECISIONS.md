# Technical decisions

| # | Date | Decision | Reason |
|---|---|---|---|
| TD-1 | 2026-12-21 | Monorepo: `backend/`, `frontend/`, `ml-service/` | One CI, one version of API contracts. |
| TD-2 | 2026-12-21 | Spring Boot 3.5.16 (latest 3.x on Maven Central) | Brief fixes 3.x; 3.5 is current. |
| TD-3 | 2026-12-21 | Dependencies added per stage (JPA/Flyway in 2, Security in 3, WebSocket in 8, Redis when needed) | Each stage stays buildable and testable. |
| TD-4 | 2026-12-21 | Tailwind CSS 4 via `@tailwindcss/vite`, theme tokens in `src/index.css` | Current Tailwind; no config file needed. |
| TD-5 | 2026-12-21 | Real matches are snapshot-driven, simulator is delivery-driven; both emit `MatchEvent` | CricketData free plan = 100 hits/day; ball-by-ball polling is not possible within that quota. |
| TD-6 | 2026-12-21 | CricketData base `https://api.cricapi.com/v1`, `apikey` query param | From CricketData's OpenAPI descriptions (apis.io). To re-verify against the dashboard docs after registration. Ball-by-ball path not yet verified. |
| TD-7 | 2026-12-21 | Secrets only via environment variables; `.env` git-ignored; `.env.example` committed | Never hardcode keys. |
| TD-8 | 2026-12-21 | CI uses Python 3.12; local container has 3.13 | Widest wheel support for XGBoost in CI. |
