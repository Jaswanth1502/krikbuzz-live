# Load test results

Run on 2026-12-21 against a single local instance: Spring Boot jar, PostgreSQL 16, local STOMP broker, with a live
simulated T20 (one ball every 500 ms). Load generator k6 1.8.3 ran on the same 4-core machine, so these numbers
are a lower bound for a dedicated server.

Command: `K6_NO_USAGE_REPORT=true k6 run -e MATCH_ID=<live match> loadtest/k6-live-match.js` (30 s, 50 HTTP readers + 50 WebSocket followers)

| Metric | Result | Threshold |
|---|---|---|
| HTTP requests | 6,001, 0 failed | < 1 % failed |
| p95 `/matches/{id}/state` | 40 ms | < 300 ms |
| p95 `/matches/{id}/events` (full log) | 35 ms | < 300 ms |
| p95 `/matches` | 36 ms | < 300 ms |
| p95 `/leaderboard` | 36 ms | < 300 ms |
| WebSocket sessions | 150, all connected (p95 connect 133 ms) | |
| Live messages delivered to followers | 2,900 | > 0 |
| Time to first live message after connecting | p95 442 ms (one ball every 500 ms) | |

Not covered: multi-instance with the Redis relay, a CricketData-backed match, and Gemini/ML latency under load.
