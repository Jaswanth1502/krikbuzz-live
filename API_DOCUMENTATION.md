# API documentation

Base path: `/api/v1`. JSON everywhere.

## Backend

| Method | Path | Auth | Description |
|---|---|---|---|
| GET | `/api/v1/info` | none | `{ "service": "krikbuzz-backend", "version": "…" }` |
| GET | `/actuator/health` | none | `{ "status": "UP" }` |

## Error format

All errors are RFC 7807 problem JSON:

```json
{ "type": "about:blank", "title": "Not Found", "status": 404, "detail": "Match 42 not found", "instance": "/api/v1/matches/42" }
```

Validation errors (400) add `"errors": { "field": "message" }`. Conflicts (duplicates, concurrent edits) return 409.

## ML service (port 8000)

| Method | Path | Description |
|---|---|---|
| GET | `/health` | `{ "status": "UP", "service": "krikbuzz-ml" }` |
| GET | `/models` | Model registry, each with `trained` and `evaluated` flags |

## External: CricketData (Stage 5)

See TECHNICAL_DECISIONS TD-6 and docs/STAGE0_REPORT.md §5.
