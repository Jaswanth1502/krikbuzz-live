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
| GET | `/api/v1/players?q=` · `/api/v1/players/{id}` | `PlayerResponse {id, fullName, teamId, teamShortName, role, battingStyle, bowlingStyle, country, dateOfBirth, gender, latestTeam, careerMatches, cricinfoId}`. `q` matches every typed word against all known spellings, most experienced first; when nothing matches, players known only by initials are matched by first initial and surname. The last four fields describe real players (`careerMatches` is 0 for demo players) |
| POST / PUT / DELETE | `/api/v1/players[/{id}]` | `{fullName, teamId?, role? (BATTER, BOWLER, ALL_ROUNDER, WICKET_KEEPER), battingStyle?, bowlingStyle?, country?, dateOfBirth?}` |
| GET | `/api/v1/tournaments` · `/{id}` | `{id, name, format, startDate, endDate}` |
| POST / PUT | `/api/v1/tournaments[/{id}]` | `{name, format, startDate?, endDate?}` |
| GET | `/api/v1/matches?status=LIVE&status=PAUSED&format=T20&category=LEAGUES&source=SIMULATED&q=India&liveFirst=true` | `MatchResponse` page (supports multi-`status`, multi-`format`, multi-`category`, `source`, `q` search on team/venue/tournament, and `liveFirst=true` ordering: LIVE/PAUSED/INNINGS_BREAK → SCHEDULED soonest-first → COMPLETED/ABANDONED newest-first, `id` tie-breaker) |
| GET | `/api/v1/matches/by-category?perCategory=6` | Returns all five categories in order (`INTERNATIONAL`, `LEAGUES`, `DOMESTIC`, `WOMEN`, `OTHER`), each `{category, total, matches[]}` using the same `status`, `source`, `format`, `q` filters. `perCategory` is clamped to `0..12` (`0` returns totals only) |
| GET | `/api/v1/matches/{id}` | `MatchResponse` |
| GET | `/api/v1/matches/{id}/scorecard` | Saved batting & bowling scorecard of a real match; reading never calls CricketData. Returns `{available, source, statusText, tossWinner, tossChoice, matchWinner, updatedAt, note, finalCard, innings[]}`; `finalCard` is false for a card taken during play |
| POST | `/api/v1/matches` | creates a SIMULATED match: `{homeTeamId, awayTeamId, format, oversPerInnings?, venue?, scheduledStart?, tournamentId?}` |
| PUT / DELETE | `/api/v1/matches/{id}` | SIMULATED + SCHEDULED only, else 409 |

`MatchResponse`: `{id, source, externalId, tournament{id,name}, homeTeam, awayTeam, format, oversPerInnings, venue, scheduledStart, status, category, tossWinnerTeamId, tossDecision, winnerTeamId, resultText, statusText, scores[{label, teamId, runs, wickets, overs}], createdAt}`

Overs rules: T20 = 20, ODI = 50, TEST = none, CUSTOM = 1–50 (required).

## Live match data (public)

| Method | Path | Notes |
|---|---|---|
| GET | `/api/v1/matches/{id}/state` | `{matchId, lastSequence, state: MatchScoreState}` |
| GET | `/api/v1/matches/{id}/events?afterSeq=0&limit=500` | events with sequence > afterSeq, oldest first: `[{sequence, type, source, occurredAt, payload}]` (payload is JSON text) |

`MatchScoreState` (abridged): `{phase, oversPerInnings, homeTeamId, awayTeamId, squads, tossWinnerTeamId, tossDecision,
innings: [{number, battingTeamId, bowlingTeamId, runs, wickets, legalBalls, extras{wides,noBalls,byes,legByes,penalty},
target, completed, strikerId, nonStrikerId, currentBowlerId, freeHitNext, battingOrder, bowlingOrder,
batters{id: {runs, balls, fours, sixes, out, dismissal, dismissedBy}}, bowlers{id: {legalBalls, runsConceded, wickets,
wides, noBalls, maidens, dots}}, fallOfWickets, currentOver}], result{type, winnerTeamId, margin, text}}`.
Use `battingOrder` / `bowlingOrder` for display order (JSON object key order is not preserved).

Delivery payload: `{kind:"DELIVERY", bowlerId, strikerId, nonStrikerId, batRuns, extrasType, extraRuns, wicketType, dismissedId}`.

## Players and video

| Method | Path | Notes |
|---|---|---|
| GET | `/api/v1/players/{id}/stats` | `{playerId, matches, batting{innings, runs, balls, outs, fours, sixes, highest, average, strikeRate}, bowling{innings, balls, runs, wickets, economy, average, best}, recentBatting[], recentBowling[], careers[], dataNote}`. Real players: `careers` has totals per format (`{format, matches, firstMatch, lastMatch, batting, bowling}`) from Cricsheet. Demo players: `careers` is empty and the rest comes from stored deliveries |
| GET | `/api/v1/players/{id}/projection?battingPosition=4` | `{available, note, batting{metric, expected, testMae, modelVersion}, bowling{…}}`; `available:false` when the ML service is off and for real players |
| GET | `/api/v1/matches/{id}/video` | `{available, provider:"licensed-link", message, stream, officialLink}`; `stream` is `{kind: YOUTUBE\|HLS, embedUrl, attribution}` or null; `officialLink` is `{name, url}` of the official broadcaster for the match's series, or null. Public |
| GET | `/api/v1/matches/streams` | `[{match, attribution, thumbnailUrl}]`: up to 12 matches in play that have a stream attached. Public |
| PUT | `/api/v1/admin/matches/{id}/video` | ADMIN. Body `{url, attribution, rightsConfirmed:true}`. `url` is a YouTube watch / live / youtu.be / embed link (stored as a `youtube-nocookie.com` embed) or an https `.m3u8` playlist. 400 if the link is not one of those or `rightsConfirmed` is not true. Records who confirmed the rights and when |
| DELETE | `/api/v1/admin/matches/{id}/video` | ADMIN. Removes the stream; 204 |
| PUT | `/api/v1/admin/matches/{id}/watch-link` | ADMIN. Body `{url}`. Saves the official broadcaster page for the match's whole series. Only https links to JioHotstar, FanCode, Sony LIV or Prime Video; 400 otherwise or if the match has no series |
| DELETE | `/api/v1/admin/matches/{id}/watch-link` | ADMIN. Removes it for the series; 204 |

## Predictions and leaderboard

| Method | Path | Auth | Notes |
|---|---|---|---|
| PUT | `/api/v1/matches/{id}/predictions/{type}` | user | `{value}`; type ∈ MATCH_WINNER (team id), TOP_SCORER / TOP_WICKET_TAKER (player id, simulated only), FIRST_INNINGS_SCORE (runs; simulated and real limited-overs matches). 409 once locked |
| GET | `/api/v1/matches/{id}/predictions/me` | user | your predictions for the match |
| GET | `/api/v1/matches/{id}/predictions/summary` | public | `{matchId, open, matchWinner: [{value, votes}]}` |
| GET | `/api/v1/users/me/predictions` | user | paged history with `homeTeam`, `awayTeam` and a readable `valueLabel` for each prediction |
| GET | `/api/v1/leaderboard?scope=GLOBAL\|MATCH\|TOURNAMENT&ref=&page=&size=` | public (token adds `me`) | `{scope, ref, totalEntries, page, size, rows: [{rank, userId, username, displayName, points, correct, total}], me}` |

`PredictionResponse`: `{id, matchId, type, value, status (OPEN, LOCKED, WON, LOST, VOID), pointsAwarded, lockedAt, settledAt, createdAt}`

## Fan chat

| Method | Path | Auth | Notes |
|---|---|---|---|
| GET | `/api/v1/matches/{id}/chat?before=&limit=50` | public | visible messages, newest first |
| POST | `/api/v1/matches/{id}/chat` | user | `{content}` (≤ 500) → 201 `ChatMessageView` · 400 rejected · 429 rate limited |
| GET | `/api/v1/admin/chat/flagged` | ADMIN | flagged messages with reasons |
| POST | `/api/v1/admin/chat/messages/{id}/hide` · `/approve` | ADMIN | `{reason?}` |

`ChatMessageView`: `{id, matchId, userId, username, displayName, content, status, moderationReason, createdAt}`

## AI (Gemini)

Optional. Without `GEMINI_API_KEY` these return 503 with `aiError: NOT_CONFIGURED`. Answers use only stored match data.

| Method | Path | Auth | Notes |
|---|---|---|---|
| GET | `/api/v1/ai/status` | public | `{configured, model, commentaryEnabled, moderationEnabled}` |
| POST | `/api/v1/matches/{id}/ask` | user | `{question}` (≤ 500) → `{answer, model, contextSequence, simulated}`; 10 per user per minute |
| GET | `/api/v1/matches/{id}/ai/commentary?limit=30` | public | latest BALL / OVER / INNINGS_SUMMARY items, newest first |
| GET | `/api/v1/matches/{id}/ai/summary/{innings}` | public read; user to generate | 409 innings not finished · 404 not generated yet (anonymous) |
| POST | `/api/v1/matches/{id}/ai/insights` | user | reused until 12 more events have happened |

`CommentaryView`: `{id, type, content, eventSequence, inningsNumber, model, createdAt}`.
Errors carry `aiError`: `NOT_CONFIGURED` 503 · `USER_LIMIT`/`RATE_LIMITED` 429 · `BLOCKED` 422 · `AUTH_FAILED`/`TRANSIENT`/`BAD_RESPONSE` 502.

## WebSocket (STOMP)

Endpoint: `ws://<host>/ws` (STOMP 1.2, heartbeats 10s). No login needed to subscribe.

| Destination | Content |
|---|---|
| `/topic/matches/{id}` | `LiveMessage {matchId, sequence, type, payload, score}` for every committed event |
| `/topic/matches/{id}/chat` | `ChatEvent {kind: MESSAGE\|REMOVED, message, removedId}` |
| `/topic/matches/{id}/ai` | `CommentaryView` for AI commentary on key moments (when enabled) |
| `/topic/matches/{id}/win-probability` | `{matchId, sequence, homeWinProbability, awayWinProbability, modelVersion, evaluated}` (20-over matches, when ML is configured) |
| `/user/queue/errors` | `{error}` for your own failed STOMP sends |
| SEND `/app/matches/{id}/chat` | `{content}`; needs `Authorization: Bearer <jwt>` header on CONNECT |

`score` = `{phase, innings, battingTeamId, runs, wickets, overs, target, strikerId, nonStrikerId, bowlerId, freeHit, result, providerStatus}`.

Reconnect protocol: remember the highest `sequence` received. After reconnecting, subscribe first, then call
`GET /api/v1/matches/{id}/events?afterSeq=<last>` and apply those; ignore live messages with `sequence <= last`.

## Admin: simulator

| Method | Path | Notes |
|---|---|---|
| POST | `/api/v1/admin/simulator/demo-teams` | creates two labelled demo teams with 11 players → `{homeTeamId, awayTeamId}` |
| POST | `/api/v1/admin/simulator/matches` | `{homeTeamId, awayTeamId, format (T20/ODI/CUSTOM), oversPerInnings?, venue?, homeXi?[11], awayXi?[11], seed?, ballIntervalMs? (50–60000, default 3000)}` → `MatchResponse` |
| GET | `/api/v1/admin/simulator/matches/{id}` | `{matchId, status, lastSequence, phase, seed, ballIntervalMs, runnerActive}` |
| POST | `…/{id}/start` · `…/pause` · `…/resume` | 409 on an invalid transition |
| POST | `…/{id}/step?count=1` | advance manually (LIVE or PAUSED) → `{applied, lastSequence, phase, completed}` |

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
| GET | `/models` | Registry: version, `trained`, `evaluated`, test metrics, dataset, limitations |
| POST | `/v1/win-probability` | `{innings 1\|2, runs, wickets, legalBalls, target? (innings 2), gender?, oversPerInnings=20}` → `{battingTeamWinProbability, modelVersion, evaluated}`; 422 for non-20-over |
| POST | `/v1/turning-points` | `{gender?, states[{sequence, battingSide HOME\|AWAY, innings, runs, wickets, legalBalls, target?}], top?, minSwing?}` → series + largest swings (`evaluated: false`) |
| POST | `/v1/player-performance/batter` | `{gender?, battingPosition, history[{runs, balls, out}]}` → `{metric: RUNS, expected, testMae, modelVersion}` |
| POST | `/v1/player-performance/bowler` | `{gender?, history[{balls, runs, wickets}]}` → `{metric: WICKETS, expected, testMae, modelVersion}` |

Backend: `GET /api/v1/matches/{id}/win-probability` (public) → `{available, note, modelVersion, evaluated, latest, series[{sequence, homeWinProbability}], turningPoints[{sequence, before, after, swing}]}`.

## Admin: CricketData integration

| Method | Path | Notes |
|---|---|---|
| GET | `/api/v1/admin/integrations/cricketdata` | `{configured, pollingEnabled, baseUrl, dailyLimit, automaticBudget, usageToday{date, requestsMade, providerHitsToday, providerHitsLimit}, scorecards{refreshesLeft, cost, keptForLiveScores, resetsAt}}` |
| POST | `/api/v1/admin/integrations/cricketdata/matches/{externalId}/sync` | one `match_info` call for that provider match id (adds toss and winner) → `{received, created, updated, skipped}` · same errors as below |
| POST | `/api/v1/admin/integrations/cricketdata/sync` | runs daily `/series` + `/series_info` discovery/import (if due, every 24h), `/currentMatches?offset=0` (if due, every 6h), and `/cricScore` score/status refresh → `{received, created, updated, skipped}` · 503 not configured · 429 budget used · 502 provider error |

## External: CricketData

Base `https://api.cricapi.com/v1`, key as `apikey` query parameter. Used: `GET /series?search=&offset=`, `GET /series_info?id=`, `GET /cricScore`, `GET /currentMatches?offset=0`, `GET /match_info?id=`, `GET /match_scorecard?id=` (saved in `provider_scorecards`).
Envelope `{status, reason?, data, info{hitsToday, hitsLimit, …}}`. Free plan: 100 hits/day.
Sources and confidence: docs/STAGE0_REPORT.md §5.
