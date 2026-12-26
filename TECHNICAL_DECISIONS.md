# Technical decisions

| # | Date | Decision | Reason |
|---|---|---|---|
| TD-1 | 2026-12-21 | Monorepo: `backend/`, `frontend/`, `ml-service/` | One CI, one version of API contracts. |
| TD-2 | 2026-12-21 | Spring Boot 3.5.16 (latest 3.x on Maven Central) | Brief fixes 3.x; 3.5 is current. |
| TD-3 | 2026-12-21 | Dependencies added per stage (JPA/Flyway in 2, Security in 3, WebSocket in 8, Redis when needed) | Each stage stays buildable and testable. |
| TD-4 | 2026-12-21 | Tailwind CSS 4 via `@tailwindcss/vite`, theme tokens in `src/index.css` | Current Tailwind; no config file needed. |
| TD-5 | 2026-12-21 | Real matches are snapshot-driven, simulator is delivery-driven; both emit `MatchEvent` | CricketData free plan = 100 hits/day; ball-by-ball polling is not possible within that quota. |
| TD-6 | 2026-12-21 | CricketData base `https://api.cricapi.com/v1`, `apikey` query param | From CricketData's OpenAPI descriptions (apis.io). To re-verify against the dashboard docs after registration. Ball-by-ball path not yet verified. |
| TD-7 | 2026-12-21 | Secrets only via environment variables; `.env` git-ignored; `.env.example` committed | Never hardcode keys. |
| TD-8 | 2026-12-21 | CI uses Python 3.12; local container has 3.13 | Widest wheel support for XGBoost in CI. |
| TD-9 | 2026-12-21 | Backend tests use a real PostgreSQL (local service / CI service container), not H2 | JSONB, partial/functional indexes and CHECK constraints must be tested on the real engine. Testcontainers can replace this when a Docker daemon is available. |
| TD-10 | 2026-12-21 | Enum columns as VARCHAR + CHECK, `@Enumerated(STRING)` | Readable data, additive migrations. |
| TD-11 | 2026-12-21 | `MatchEvent` and `MatchState` live in package `match` | They belong to the match aggregate; `scoring` stays pure. |
| TD-12 | 2026-12-21 | Added table `api_usage` beyond the 17 required entities | CricketData quota is 100 hits/day; usage must be persisted across restarts. |
| TD-13 | 2026-12-21 | JWT via Spring Security OAuth2 resource server (Nimbus), HS256 | First-party Spring support; no extra JWT library. One backend service, so a shared symmetric key is sufficient. |
| TD-14 | 2026-12-21 | Tokens returned in the JSON body and sent as `Authorization: Bearer`; CSRF disabled | No auth cookies, so CSRF does not apply. Frontend keeps the access token in memory and the refresh token in localStorage (revisited in Stage 14). |
| TD-15 | 2026-12-21 | Public GET on `/api/v1/**` except `/users/**` and `/admin/**` | Scores and match data are public; personal data and writes need a token. |
| TD-16 | 2026-12-21 | Team deletion refused while players or matches reference it | Keeps match history intact and gives admins a clear 409 instead of silently orphaning players. |
| TD-17 | 2026-12-21 | Pages serialized as `{content, page:{size, number, totalElements, totalPages}}` (Spring Data VIA_DTO) | Stable JSON contract for the frontend. |
| TD-18 | 2026-12-21 | Every HTTP attempt (including retries) counts against the daily budget | CricketData counts each hit; under-counting would overrun the 100/day plan. |
| TD-19 | 2026-12-21 | Polling off by default (`CRICKETDATA_POLLING_ENABLED`), 10-minute interval, budget 90 automatic + 10 manual | Free plan is 100 hits/day. |
| TD-20 | 2026-12-21 | In-process TTL cache for provider responses; Redis later | Single instance today; Redis arrives with WebSocket fan-out (Stage 8). |
| TD-21 | 2026-12-21 | Imported teams keyed by (CRICKETDATA, lower-case team name) | The documented list schema has team names but no team ids. |
| TD-22 | 2026-12-21 | Real match status changes only on explicit provider flags (`matchStarted`/`matchEnded`) or, if absent, on the first score | Never invent match state. |
| TD-23 | 2026-12-21 | Scoring engine built in Stage 6 | The simulator needs it to know when overs, innings and the match end. |
| TD-24 | 2026-12-21 | Events are the source of truth; `match_states` is a cache rebuilt by replay | Enables reconnection, replay and audit. |
| TD-25 | 2026-12-21 | Per-match write serialization via `SELECT … FOR UPDATE` on `match_states` | Sequence numbers stay gap-free even with the runner and manual steps racing. |
| TD-26 | 2026-12-21 | Simulator randomness = f(seed, sequence) | Deterministic, testable, survives restarts without storing RNG state. |
| TD-27 | 2026-12-21 | Simulator supports limited-overs formats only | TEST rules (follow-on, declarations, draws) are out of scope for the demo. |
| TD-28 | 2026-12-21 | Wicket on a free hit: only run out / obstructing / handled ball, including off a wide | Laws of cricket (free hit). |
| TD-29 | 2026-12-21 | Provider snapshot external id = SHA-256 of status text + score lines | Polling the same score is a no-op; any change is one new event. |
| TD-30 | 2026-12-21 | `deliveries.extras_runs` includes the 1-run wide/no-ball penalty | `runs_batter + extras_runs` sums to the innings total. |
| TD-31 | 2026-12-21 | Spring simple broker; Redis Pub/Sub relay only when `REALTIME_REDIS_RELAY=true` | Brief: Redis only where needed for cross-instance distribution. |
| TD-32 | 2026-12-21 | Clients use sequence numbers for gap detection and REST replay for recovery | No server-side per-client buffers; works across reconnects and instances. |
| TD-33 | 2026-12-21 | Points: winner 10, top scorer 25, top wicket-taker 25, first-innings score 30/20/10 within 5/10/20 | Harder calls earn more; simple to explain in the UI. |
| TD-34 | 2026-12-21 | Ties and unknowable outcomes are VOID and do not count toward accuracy | Fairness; real matches lack player stats on the free plan. |
| TD-35 | 2026-12-21 | Lock and settle run synchronously in the status-change transaction | A prediction can never slip in after the start, and settlement cannot be half-applied. |
| TD-36 | 2026-12-21 | Chat rate limit is in-process | Per-instance limits are acceptable for chat; move to Redis if abuse appears across instances. |
| TD-37 | 2026-12-21 | Blocked words FLAG (hidden, admin review) rather than silently drop | Fewer false positives reach users as hard failures; moderators see context. |
| TD-38 | 2026-12-21 | Call Gemini over REST with `RestClient`, not an SDK | No official Java SDK dependency needed for one endpoint; request shape verified from Google's discovery document. |
| TD-39 | 2026-12-21 | Default model `gemini-3.8-flash`, overridable with `GEMINI_MODEL` | Listed in the official SDK README; fast and cheap enough for live commentary. |
| TD-40 | 2026-12-21 | Grounding: the prompt carries a text context built only from stored data, plus a DATA SOURCE label | The model cannot invent current match facts it was not given, and never mistakes a simulation for a real fixture. |
| TD-41 | 2026-12-21 | AI commentary is best-effort: one worker thread, queue of 8, skip when full | Live scoring must never wait on an LLM. |
| TD-42 | 2026-12-21 | AI moderation can only FLAG and fails open | A model outage or false positive must not silence the chat; admins make the final call. |
| TD-43 | 2026-12-21 | Train on Cricsheet international T20s; split by date (train <2024, validate 2024, test 2025+) | Real open data (ODC-BY); a time split mimics predicting future matches and avoids leakage. |
| TD-44 | 2026-12-21 | Separate first-innings and chase models with monotonic constraints | Different situations; constraints prevent nonsense like more runs lowering the chance. |
| TD-45 | 2026-12-21 | Store models as XGBoost JSON plus metadata, commit them (≈1.5 MB) | No pickle loading; the service works from a fresh checkout and every number traces to its data. |
| TD-46 | 2026-12-21 | Win probability only for 20-over matches; the service refuses others with 422 | The model has never seen other formats; refusing is more honest than extrapolating. |
| TD-47 | 2026-12-21 | Turning points are the largest consecutive swings of the win-probability series, labelled not evaluated | There is no ground truth for "turning point"; we do not invent a metric. |
| TD-48 | 2026-12-21 | Match centre is one route with nested tabs sharing one `useLiveMatch` | One live subscription per match view; tabs never disagree about the score. |
| TD-49 | 2026-12-21 | Player stats computed on read from `deliveries` (no stats table) | Always consistent with the event log; volumes are small. Add a materialised view if it gets slow. |
| TD-50 | 2026-12-21 | Chat is sent over REST, received over STOMP | REST gives clear per-request errors (rate limit, moderation); STOMP is used for fan-out. |
| TD-51 | 2026-12-21 | ML image installs `xgboost-cpu` instead of `xgboost` | The default Linux wheel pulls the CUDA NCCL library (≈1 GB) that inference never uses; the image dropped from 1.97 GB to 929 MB. Same API and model format. |
| TD-52 | 2026-12-21 | Multi-stage Dockerfiles, non-root runtime users, JRE-only and slim runtime bases, health checks in every image | Small attack surface; compose and hosts can gate startup on health. |
| TD-53 | 2026-12-21 | In Docker the web container's nginx proxies `/api` and `/ws` to the backend | One origin for the browser, so no CORS or WebSocket origin issues in the container setup. Vercel uses explicit API/WS URLs instead. |
| TD-54 | 2026-12-21 | Backend honours `PORT` when `SERVER_PORT` is unset; Redis TLS via `REDIS_SSL` | Works on common container hosts and managed Redis without code changes. |
| TD-55 | 2026-12-22 | Send `thinkingLevel: low` and add 1,024 tokens of headroom to `maxOutputTokens` | Gemini 3 counts thinking against the output limit; with 400 tokens, 384 went to thinking and answers were cut mid-sentence. Low thinking is enough for grounded match questions. |
| TD-56 | 2026-12-22 | Toss and winner come from `match_info`, refreshed per match by an admin, not on every poll | `currentMatches` lacks them, and calling `match_info` for every listed match would spend the 100-call daily quota. |
| TD-57 | 2026-12-22 | AI requests get a 150 s client timeout, other requests keep 15 s | Gemini answered in 5 to 130 s during live testing; a shorter client timeout discarded answers the server had paid for. |
| TD-58 | 2026-12-24 | Two themes (Night default, Day) from one set of CSS variables mapped to Tailwind tokens, switched by `data-theme` on `<html>` and saved per browser | Components use semantic names (`bg-panel`, `text-accent`) so a theme is one CSS block, not a second copy of every class. Team chart colours per theme were checked with the colour-blind palette validator |
| TD-59 | 2026-12-24 | Live video plays only from a link an admin attaches and confirms they have the rights to show: YouTube Live (embedded via youtube-nocookie) or an https HLS playlist from a licensed partner | We hold no broadcast rights, so nothing is scraped or guessed. `NoVideoProvider` was replaced by `StoredVideoProvider`; the HLS player (`hls.js`) loads only when an HLS stream is shown |
| TD-60 | 2026-12-26 | Series-first CricketData sync: daily `/series` search + `/series_info` for top 10 prioritized series overlapping `[-7d, +14d]`, `/currentMatches` every 6h, `/cricScore` every 30m for scores/status (1 hit each); `/matches` removed from regular poll | `/currentMatches?offset=0` returns only 25 of 48 matches and misses major tours/India/BBL fixtures. `/cricScore` returns 152 matches with matching IDs and scores in 1 hit, keeping daily usage around ~72/100. Sync timestamps and followed series live in Redis (with in-memory fallback) so restarts do not repeat daily calls |
| TD-61 | 2026-12-26 | Preserve stored snapshot score lines when an incoming snapshot has empty scores | `/series_info` rows lack `score` and `/cricScore` may send empty scores during delays; previously `ProviderSnapshotRecorder` overwrote valid stored scores with empty arrays whenever `statusText` was present |
| TD-62 | 2026-12-26 | Real matches get their worm, Manhattan, commentary and T20 win probability from the stored `SCORE_SNAPSHOT` history, with no extra CricketData requests | Each saved update has runs, wickets and overs, which is what the charts and the model need. Points are joined by straight lines and marked with dots; rates are averages between updates. Nothing between updates is invented. Matches with only a final score show totals instead |
| TD-63 | 2026-12-26 | Batting order of a real match: toss, then the side that had a score first, then the result text, else unknown | `/cricScore` lists sides in fixture order, not batting order. Unknown order means no win probability and a VOID first-innings prediction |
| TD-64 | 2026-12-26 | No win probability after a status mentions reduced overs, DLS or a revised target | The model only knows full 20-over games and the feed has no revised target |
| TD-65 | 2026-12-26 | Scorecards of finished real matches load automatically for every team (followed series first, newest first), at most one a minute, within `CRICKETDATA_SCORECARD_AUTO_DAILY_HITS` (30) and never using hits held for India or the last 20 kept for live scores | Before, a scorecard appeared only when an admin asked. What does not fit in a day is loaded on a later day (4 days back, 9 for Tests). Live matches refresh every 30 minutes only when a scorecard costs at most 2 hits |
| TD-66 | 2026-12-26 | The cost of a scorecard is what CricketData reports in `info.hitsUsed`; `CRICKETDATA_SCORECARD_COST` (10) is only the assumption before the first one | Their pricing page says one use is one hit and does not list a different price for scorecards, so 10 is unconfirmed. Calls that cost more than 1 are not retried |
| TD-67 | 2026-12-26 | Scorecards are stored in PostgreSQL (`provider_scorecards`, V6) instead of only Redis | A paid-for card must not disappear with the cache. Cards already in Redis are still read |
| TD-68 | 2026-12-26 | The Scorecard page has one layout for demo and real matches, as on Google and other cricket apps: a tab per innings, dismissal under the batter's name, extras and total rows, then bowling. Live matches open on the current innings | Familiar to fans and fits a phone without sideways scrolling. Fall of wickets and yet to bat appear only for demo matches, because the feed does not give them; nothing is invented |
