# Project status

_Last updated: 2026-12-21_

| Stage | Name | Status |
|---|---|---|
| 0 | Inspect repository | ✅ Done (greenfield, see docs/STAGE0_REPORT.md) |
| 1 | Architecture and development environment | ✅ Done |
| 2 | Backend foundation and database | ✅ Done |
| 3 | Authentication and authorization | ✅ Done |
| 4 | Teams, players and match management | ✅ Done |
| 5 | CricketData integration | ⏳ Next |
| 6–16 | See ARCHITECTURE.md §Stages | Not started |

## Stage 1 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Backend `./mvnw verify` | ✅ 2 tests pass (`/api/v1/info`, `/actuator/health`) |
| Frontend `npm test` / `build` / `lint` | ✅ 2 tests pass, build OK, lint clean |
| ML service `pytest` | ✅ 2 tests pass |
| `docker compose config` | ✅ valid |
| `docker compose up` | ⚠️ not run: no Docker daemon in the build container. Postgres 16 and Redis 7 verified natively instead. |
| CI workflow | ⚠️ written, not yet run (no GitHub repository yet) |

## Stage 2 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Flyway V1 applies on empty PostgreSQL 16 | ✅ 18 tables + history, at startup and in tests |
| Hibernate `ddl-auto=validate` against Flyway schema | ✅ context starts, so all 18 mappings match |
| Constraints (FK, unique, check) enforced | ✅ 10 integration tests on real PostgreSQL |
| Error responses (RFC 7807 problem JSON) | ✅ 4 tests |
| Backend `./mvnw verify` | ✅ 16 tests, 0 failures |
| Backend starts and connects to PostgreSQL | ✅ `/actuator/health` UP with DB |

## Stage 3 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| Register, login (username or email), refresh, logout | ✅ integration tests + live smoke test |
| Passwords stored with bcrypt; refresh tokens stored as SHA-256 hashes only | ✅ |
| Refresh rotation; reuse of a rotated token revokes all of the user's tokens | ✅ test |
| `/api/v1/users/me` needs a token (401 without), `/api/v1/admin/**` needs ADMIN (403 for USER) | ✅ tests + live |
| Tampered JWT rejected | ✅ test |
| Startup refuses a missing/short `JWT_SECRET` | ✅ unit test + live check |
| Backend `./mvnw verify` | ✅ 27 tests, 0 failures |

## Stage 4 acceptance (verified 2026-12-21)

| Check | Result |
|---|---|
| CRUD for teams, players, tournaments; create/edit/delete for matches | ✅ integration tests |
| Reads public, writes ADMIN-only (401 anonymous, 403 USER) | ✅ |
| Format rules: T20=20, ODI=50, TEST unlimited, CUSTOM 1–50 overs | ✅ unit tests |
| A team cannot play itself; unknown team/tournament → 404 | ✅ |
| Manually created matches are always SIMULATED; imported matches are read-only | ✅ |
| Only SCHEDULED matches can be edited or deleted (409 otherwise) | ✅ |
| Teams with players or matches cannot be deleted (409) | ✅ |
| Match list filters by status (multi) and source | ✅ |
| Backend `./mvnw verify` | ✅ 37 tests, 0 failures |

## Pending / blockers

- **GitHub repository not chosen yet.** Code lives in a temporary container plus a backup in project files.
- CricketData account + API key (Stage 5). The host `api.cricapi.com` must be allowed in the environment network settings.
- Gemini API key (Stage 11).

## Known bugs

None open.
