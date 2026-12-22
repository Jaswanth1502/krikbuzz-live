Synthetic test fixtures shaped after CricketData's published OpenAPI schema
(envelope `{status, data, info}`; match fields `id, name, matchType, status, venue, dateTimeGMT, teams, score`).
They are NOT captured API responses and contain no real match data. Replace with recorded responses
once a real API key is available (Stage 5 live verification).

`match-info-recorded.json` is a real `match_info` response recorded on 2026-12-22 (Vijay Hazare Trophy,
Karnataka vs Kerala) with the `apikey` field removed. It shows provider quirks the code must handle: the toss
winner in lower case ("kerala") and an innings label that names both teams ("Karnataka,Kerala Inning 1").
