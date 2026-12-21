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

## Catalog and matches

Reads are public. Writes need an ADMIN token. Lists are paged: `?page=0&size=20&sort=name,asc`.

| Method | Path | Notes |
|---|---|---|
| GET | `/api/v1/teams?q=` | search by name or exact short name |
| GET | `/api/v1/teams/{id}` | `TeamResponse {id, name, shortName, country, logoUrl}` |
| GET | `/api/v1/teams/{id}/players` | squad, `PlayerResponse[]` |
| POST / PUT | `/api/v1/teams`, `/api/v1/teams/{id}` | `{name, shortName (2–10 alnum, stored upper-case), country?, logoUrl? (https)}` |
| DELETE | `/api/v1/teams/{id}` | 409 while players or matches reference it |
| GET | `/api/v1/players?q=` · `/api/v1/players/{id}` | `PlayerResponse {id, fullName, teamId, teamShortName, role, battingStyle, bowlingStyle, country, dateOfBirth}` |
| POST / PUT / DELETE | `/api/v1/players[/{id}]` | `{fullName, teamId?, role? (BATTER, BOWLER, ALL_ROUNDER, WICKET_KEEPER), battingStyle?, bowlingStyle?, country?, dateOfBirth?}` |
| GET | `/api/v1/tournaments` · `/{id}` | `{id, name, format, startDate, endDate}` |
| POST / PUT | `/api/v1/tournaments[/{id}]` | `{name, format, startDate?, endDate?}` |
| GET | `/api/v1/matches?status=LIVE&status=PAUSED&source=SIMULATED` | `MatchResponse` page |
| GET | `/api/v1/matches/{id}` | `MatchResponse` |
| POST | `/api/v1/matches` | creates a SIMULATED match: `{homeTeamId, awayTeamId, format, oversPerInnings?, venue?, scheduledStart?, tournamentId?}` |
| PUT / DELETE | `/api/v1/matches/{id}` | SIMULATED + SCHEDULED only, else 409 |

`MatchResponse`: `{id, source, externalId, tournament{id,name}, homeTeam, awayTeam, format, oversPerInnings, venue, scheduledStart, status, tossWinnerTeamId, tossDecision, winnerTeamId, resultText, createdAt}`

Overs rules: T20 = 20, ODI = 50, TEST = none, CUSTOM = 1–50 (required).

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

## Admin: CricketData integration

| Method | Path | Notes |
|---|---|---|
| GET | `/api/v1/admin/integrations/cricketdata` | `{configured, pollingEnabled, baseUrl, dailyLimit, automaticBudget, usageToday{date, requestsMade, providerHitsToday, providerHitsLimit}}` |
| POST | `/api/v1/admin/integrations/cricketdata/sync` | fetch `/currentMatches` now → `{received, created, updated, skipped}` · 503 not configured · 429 budget used · 502 provider error |

## External: CricketData

Base `https://api.cricapi.com/v1`, key as `apikey` query parameter. Used: `GET /currentMatches?offset=0`, `GET /match_info?id=`.
Envelope `{status, reason?, data, info{hitsToday, hitsLimit, …}}`. Free plan: 100 hits/day.
Sources and confidence: docs/STAGE0_REPORT.md §5.
