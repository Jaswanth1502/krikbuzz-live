# Setup guide

## Prerequisites
Java 21, Node 22+, Python 3.12+, Docker (or local PostgreSQL 16 + Redis 7).

## 1. Configure
```bash
cp .env.example .env   # set POSTGRES_PASSWORD at minimum
```
Optional: set `GEMINI_API_KEY` to turn on Ask the Match, summaries and insights. Commentary and AI moderation
have their own switches (`GEMINI_COMMENTARY_ENABLED`, `GEMINI_MODERATION_ENABLED`) because they use quota
automatically.

## 2. Infrastructure
```bash
docker compose up -d postgres redis   # postgres:5432, redis:6379 for local development
```
To run the whole application in containers instead (web on http://localhost:8081), set `JWT_SECRET` in `.env`
and run `docker compose up -d --build --wait`. See [DEPLOYMENT.md](DEPLOYMENT.md).

## 3. Test database
Backend tests need a PostgreSQL database `krikbuzz_test`. Defaults: `localhost:5432`, user `krikbuzz`,
password `krikbuzz_local_dev` (local-only). Override with `TEST_DB_URL`, `TEST_DB_USER`, `TEST_DB_PASSWORD`.

```bash
createuser -P krikbuzz && createdb -O krikbuzz krikbuzz && createdb -O krikbuzz krikbuzz_test
```

## 4. Backend
```bash
cd backend
export POSTGRES_PASSWORD=... JWT_SECRET=$(openssl rand -base64 48)
./mvnw spring-boot:run       # http://localhost:8080/api/v1/info
./mvnw verify                # tests
```

## 5. Frontend
```bash
cd frontend
npm install
npm run dev                  # http://localhost:5173 (proxies /api to :8080)
npm test
```

## 6. ML service
```bash
cd ml-service
python -m venv .venv && . .venv/bin/activate
pip install -r requirements-dev.txt
uvicorn app.main:app --reload --port 8000
pytest
```

## 7. End-to-end, contract and load tests

These run against a running stack (backend on 8080, frontend dev server on 5173, ML service on 8000).

```bash
# Playwright (needs an ADMIN account, e.g. from ADMIN_EMAIL/ADMIN_USERNAME/ADMIN_PASSWORD at backend start)
cd frontend && npx playwright install chromium   # or set E2E_CHROME_PATH to an installed Chrome
E2E_ADMIN_LOGIN=admin E2E_ADMIN_PASSWORD=... npx playwright test

# Postman collection via Newman
npx newman run postman/krikbuzz.postman_collection.json --env-var baseUrl=http://localhost:8080

# k6 (start a simulated match first; MATCH_ID must be LIVE)
K6_NO_USAGE_REPORT=true k6 run -e MATCH_ID=<id> loadtest/k6-live-match.js
```
