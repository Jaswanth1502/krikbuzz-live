# API documentation

Base path: `/api/v1`. JSON everywhere.

## Backend

| Method | Path | Auth | Description |
|---|---|---|---|
| GET | `/api/v1/info` | none | `{ "service": "krikbuzz-backend", "version": "…" }` |
| GET | `/actuator/health` | none | `{ "status": "UP" }` |

## ML service (port 8000)

| Method | Path | Description |
|---|---|---|
| GET | `/health` | `{ "status": "UP", "service": "krikbuzz-ml" }` |
| GET | `/models` | Model registry, each with `trained` and `evaluated` flags |

## External: CricketData (Stage 5)

See TECHNICAL_DECISIONS TD-6 and docs/STAGE0_REPORT.md §5.
