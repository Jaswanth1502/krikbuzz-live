# Setup guide

## Prerequisites
Java 21, Node 22+, Python 3.12+, Docker (or local PostgreSQL 16 + Redis 7).

## 1. Configure
```bash
cp .env.example .env   # set POSTGRES_PASSWORD at minimum
```

## 2. Infrastructure
```bash
docker compose up -d   # postgres:5432, redis:6379
```

## 3. Backend
```bash
cd backend
./mvnw spring-boot:run       # http://localhost:8080/api/v1/info
./mvnw verify                # tests
```

## 4. Frontend
```bash
cd frontend
npm install
npm run dev                  # http://localhost:5173 (proxies /api to :8080)
npm test
```

## 5. ML service
```bash
cd ml-service
python -m venv .venv && . .venv/bin/activate
pip install -r requirements-dev.txt
uvicorn app.main:app --reload --port 8000
pytest
```
