# Deployment guide

For the free setup (Render and Neon, one web address, no server to manage), follow [DEPLOY_FREE.md](DEPLOY_FREE.md).

Krikbuzz Live ships as three independent services plus two managed data stores:

| Piece | Artifact | Suggested hosting |
|---|---|---|
| Frontend (React SPA) | `frontend/` static build, or `frontend/Dockerfile` (nginx) | Vercel (static) |
| Backend (Spring Boot) | `backend/Dockerfile` | Any container host (Cloud Run, Render, Fly.io, ECS, Azure Container Apps…) |
| ML service (FastAPI) | `ml-service/Dockerfile` (models are baked into the image) | A separate container host or service |
| PostgreSQL 16 | — | Managed PostgreSQL (Neon, Supabase, RDS, Cloud SQL…) |
| Redis 7 | — | Managed Redis (Upstash, ElastiCache, Redis Cloud…) |

Nothing in this repository contains a secret. Every credential below is set in the hosting provider's
secret/environment settings, never in code or in a committed file.

## 1. Run the whole stack locally with Docker Compose

```bash
cp .env.example .env          # set POSTGRES_PASSWORD and JWT_SECRET (openssl rand -base64 48)
docker compose up -d --build --wait
# web http://localhost:8081 · API http://localhost:8080 · ML http://localhost:8000
docker compose down           # keeps the database volume; add -v ONLY if you want to delete all data
```

Compose starts PostgreSQL and Redis first, then the ML service, then the backend (Flyway migrates the schema on
start), then the web container. Each service has a health check and the next one waits for it. The web container
(nginx) serves the SPA and proxies `/api/` and `/ws` (with WebSocket upgrade) to the backend, so the browser
sees a single origin.

## 2. Database (managed PostgreSQL)

1. Create a PostgreSQL 16 database and a user that owns it.
2. Set on the backend: `DB_URL=jdbc:postgresql://<host>:5432/<db>?sslmode=require`, `POSTGRES_USER`,
   `POSTGRES_PASSWORD`.
3. The backend runs Flyway migrations (`backend/src/main/resources/db/migration`) on every start. Migrations only
   add; none of them drop tables or data. Hibernate runs with `ddl-auto=validate`, so it never changes the schema.
4. Take backups with the provider's tooling before upgrading to a release that adds a migration.

## 3. Redis (managed)

Set `REDIS_HOST`, `REDIS_PORT`, `REDIS_USERNAME` (if the provider uses ACL users), `REDIS_PASSWORD` and
`REDIS_SSL=true` for TLS endpoints. Set `REALTIME_REDIS_RELAY=true` whenever more than one backend instance runs,
so WebSocket messages published on one instance reach clients connected to the others.

## 4. ML service

```bash
docker build -t krikbuzz-ml ml-service
docker run -p 8000:8000 krikbuzz-ml
```

The image contains the trained models from `ml-service/models/` (see `ml-service/evaluation/MODEL_REPORT.md`).
It needs no secrets. Expose it only to the backend if your host supports private networking; it has no
authentication of its own. Health: `GET /health`, loaded models: `GET /models`.
Optional: `KRIKBUZZ_MODELS_DIR` to load models from another path.

## 5. Backend

```bash
docker build -t krikbuzz-backend backend
```

The container listens on `SERVER_PORT`, else `PORT` (set by most container hosts), else 8080. Health:
`GET /actuator/health`.

| Variable | Required | Purpose |
|---|---|---|
| `DB_URL`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | yes | PostgreSQL connection |
| `JWT_SECRET` | yes | HS256 signing key, at least 32 bytes; startup fails without it |
| `CORS_ALLOWED_ORIGINS` | yes | Comma-separated frontend origins, e.g. `https://krikbuzz.vercel.app`. Also used as the allowed WebSocket origins |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_USERNAME`, `REDIS_PASSWORD`, `REDIS_SSL` | yes if Redis used | Redis connection |
| `REALTIME_REDIS_RELAY` | for >1 instance | Fan out live events across instances |
| `ML_SERVICE_URL` | no | e.g. `https://ml.internal.example`; empty turns win probability and projections off |
| `ADMIN_EMAIL`, `ADMIN_USERNAME`, `ADMIN_PASSWORD` | no | Creates the first admin on startup if it does not exist |
| `CRICKETDATA_API_KEY`, `CRICKETDATA_POLLING_ENABLED` | no | Real match data from CricketData.org; empty = off |
| `GEMINI_API_KEY`, `GEMINI_MODEL`, `GEMINI_READ_TIMEOUT`, `GEMINI_THINKING_LEVEL`, `GEMINI_COMMENTARY_ENABLED`, `GEMINI_MODERATION_ENABLED` | no | AI features; empty key = AI endpoints return 503 |
| `PLAYER_IMPORT_ENABLED` | no | `true` (default) loads the bundled real-player directory after startup, once per version of the files |
| `KRIKBUZZ_CHAT_BLOCKED_WORDS` | no | Words that send a chat message to moderator review |

WebSockets: the host and any load balancer in front of the backend must allow WebSocket upgrades on `/ws` and long-lived
connections (set idle timeouts above 60 s). With several instances, enable `REALTIME_REDIS_RELAY`; sticky sessions
are not required.

## 6. Frontend on Vercel

1. Import the repository in Vercel and set **Root Directory** to `frontend`. Framework preset: Vite
   (build `npm run build`, output `dist`).
2. Environment variables (read at build time, so redeploy after changing them):
   - `VITE_API_BASE_URL=https://<backend-host>/api/v1`
   - `VITE_WS_URL=wss://<backend-host>/ws`
3. `frontend/vercel.json` rewrites every non-asset path to `index.html`, so deep links such as `/matches/12/scorecard`
   work.
4. Add the Vercel URL (and any custom domain) to the backend's `CORS_ALLOWED_ORIGINS`.

Alternative: deploy `frontend/Dockerfile` next to the backend. Its nginx proxies `/api` and `/ws` to a host called
`backend:8080`; edit `frontend/docker/nginx.conf` if the backend has another address.

## 7. CI

`.github/workflows/ci.yml` runs on pushes to `main` and `develop` and on pull requests: backend `mvnw verify`
against PostgreSQL and Redis service containers, frontend lint/test/build, ML pytest, and then a `docker` job that
builds all three images with `docker compose build`, starts the stack, and smoke-tests it through the web
container.

## 8. Release checklist

- [ ] `JWT_SECRET` and database password generated fresh for the environment and stored as secrets
- [ ] `CORS_ALLOWED_ORIGINS` lists exactly the production frontend origins
- [ ] Database backup taken before a release with a new migration
- [ ] `/actuator/health` (backend) and `/health` (ML) wired to the host's health checks
- [ ] Admin account created (bootstrap variables), then `ADMIN_PASSWORD` removed from the environment
- [ ] API keys that were ever pasted into a chat, ticket or email are rotated before production
- [ ] Optional providers: CricketData and Gemini keys added only when you have accounts; the app works without them
