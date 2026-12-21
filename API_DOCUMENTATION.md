# API documentation

Base path: `/api/v1`. JSON everywhere.

## Backend

| Method | Path | Auth | Description |
|---|---|---|---|
| GET | `/api/v1/info` | none | `{ "service": "krikbuzz-backend", "version": "…" }` |
| GET | `/actuator/health` | none | `{ "status": "UP" }` |

## Authentication

| Method | Path | Auth | Body → Response |
|---|---|---|---|
| POST | `/api/v1/auth/register` | none | `{email, username, password, displayName?}` → 201 `AuthResponse` · 409 duplicate · 400 validation |
| POST | `/api/v1/auth/login` | none | `{login, password}` (login = username or email) → `AuthResponse` · 401 |
| POST | `/api/v1/auth/refresh` | none | `{refreshToken}` → new `AuthResponse` (old token revoked) · 401 |
| POST | `/api/v1/auth/logout` | none | `{refreshToken}` → 204 |
| GET | `/api/v1/users/me` | user | → `UserResponse` |
| PATCH | `/api/v1/users/me` | user | `{displayName}` → `UserResponse` |
| GET | `/api/v1/admin/users?page=&size=` | ADMIN | → `{content: UserResponse[], page: {size, number, totalElements, totalPages}}` |

`AuthResponse`: `{accessToken, accessTokenExpiresAt, refreshToken, refreshTokenExpiresAt, tokenType: "Bearer", user}`
`UserResponse`: `{id, email, username, displayName, role: "USER"|"ADMIN", createdAt}`

Access rules: GET `/api/v1/**` is public except `/users/**` and `/admin/**`; all other methods need a token.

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
