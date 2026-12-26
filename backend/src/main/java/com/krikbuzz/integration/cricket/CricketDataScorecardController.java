package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.match.TossDecision;
import com.krikbuzz.team.Team;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Serves full Cricbuzz-style batting &amp; bowling scorecards for real CricketData matches via
 * {@code GET /match_scorecard?id=}. Results are cached in Redis (24h for completed matches, 2m for live)
 * because CricketData charges 10 hits per scorecard request.
 */
@RestController
@RequestMapping("/api/v1/matches/{matchId}")
public class CricketDataScorecardController {

    private static final Logger log = LoggerFactory.getLogger(CricketDataScorecardController.class);
    private static final String CACHE_PREFIX = "cricketdata:scorecard:";
    private static final Duration COMPLETED_TTL = Duration.ofHours(24);
    private static final Duration LIVE_TTL = Duration.ofMinutes(2);

    private final MatchRepository matches;
    private final CricketDataProvider provider;
    private final CricketDataProperties props;
    private final CricketDataSyncStateStore stateStore;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public CricketDataScorecardController(MatchRepository matches, CricketDataProvider provider,
                                          CricketDataProperties props, CricketDataSyncStateStore stateStore,
                                          StringRedisTemplate redis, ObjectMapper mapper) {
        this.matches = matches;
        this.provider = provider;
        this.props = props;
        this.stateStore = stateStore;
        this.redis = redis;
        this.mapper = mapper;
    }

    public record ScorecardResponse(
            boolean available,
            String source,
            String statusText,
            String tossWinner,
            String tossChoice,
            String matchWinner,
            Instant updatedAt,
            String note,
            List<InningsCard> innings) {
    }

    public record InningsCard(
            String inning,
            Integer runs,
            Integer wickets,
            String overs,
            Integer extras,
            List<BattingRow> batting,
            List<BowlingRow> bowling) {
    }

    public record BattingRow(
            String name,
            String dismissal,
            int runs,
            int balls,
            int fours,
            int sixes,
            double strikeRate,
            boolean notOut) {
    }

    public record BowlingRow(
            String name,
            String overs,
            int maidens,
            int runs,
            int wickets,
            double economy,
            int wides,
            int noBalls) {
    }

    /** Public read: serves saved/cached scorecard ONLY. Never calls CricketData on visitor page loads. */
    @GetMapping("/scorecard")
    public ScorecardResponse scorecard(@PathVariable long matchId) {
        Match match = matches.findWithTeamsById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", matchId));
        if (match.getSource() != MatchSource.CRICKETDATA || match.getExternalId() == null) {
            return new ScorecardResponse(false, match.getSource().name(), null, null, null, null,
                    null, "Full provider scorecard is only for CricketData matches.", List.of());
        }
        if (match.getStatus() == MatchStatus.SCHEDULED) {
            return new ScorecardResponse(false, "CRICKETDATA", null, null, null, null,
                    null, "This match has not started yet. The scorecard will appear once play begins.", List.of());
        }

        String cacheKey = CACHE_PREFIX + match.getExternalId();
        try {
            String cached = redis.opsForValue().get(cacheKey);
            if (cached != null) {
                return mapper.readValue(cached, ScorecardResponse.class);
            }
        } catch (Exception e) {
            log.debug("Redis scorecard cache read skipped: {}", e.getMessage());
        }

        return new ScorecardResponse(false, "CRICKETDATA", null, null, null, null,
                null, "Full scorecard has not been synced yet. An admin can refresh it from CricketData.",
                List.of());
    }

    /** Admin-only fetch &amp; cache. Enforces daily scorecard limit and counts real hit cost (10). */
    public ScorecardResponse fetchAndCacheByExternalId(String externalId) {
        Match match = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, externalId)
                .orElseThrow(() -> new ResourceNotFoundException("CricketData match", externalId));
        if (!stateStore.tryReserveScorecardCall(props.scorecardDailyLimit())) {
            throw new CricketDataException(CricketDataException.Kind.QUOTA_EXHAUSTED,
                    "Daily scorecard refresh limit (" + props.scorecardDailyLimit() + ") reached");
        }
        JsonNode data = provider.scorecardData(match.getExternalId(), CricketProvider.RequestPriority.MANUAL)
                .orElseThrow(() -> new CricketDataException(CricketDataException.Kind.BAD_RESPONSE,
                        "CricketData returned no scorecard for that match"));
        if (!data.path("scorecard").isArray() || data.path("scorecard").isEmpty()) {
            return new ScorecardResponse(false, "CRICKETDATA", text(data, "status"),
                    text(data, "tossWinner"), text(data, "tossChoice"), text(data, "matchWinner"),
                    Instant.now(), "Detailed scorecard is not yet available from CricketData for this match.",
                    List.of());
        }
        ScorecardResponse res = map(data);
        enrichMatchMetadata(match, res);
        try {
            Duration ttl = match.getStatus() == MatchStatus.COMPLETED ? COMPLETED_TTL : LIVE_TTL;
            redis.opsForValue().set(CACHE_PREFIX + match.getExternalId(), mapper.writeValueAsString(res), ttl);
        } catch (Exception e) {
            log.debug("Redis scorecard cache write skipped: {}", e.getMessage());
        }
        return res;
    }

    private void enrichMatchMetadata(Match match, ScorecardResponse res) {
        boolean changed = false;
        if (match.getTossWinner() == null && res.tossWinner() != null) {
            Team tw = ProviderMatchImporter.teamNamed(res.tossWinner(), match.getHomeTeam(), match.getAwayTeam());
            TossDecision td = ProviderMatchImporter.tossDecision(res.tossChoice());
            if (tw != null && td != null) {
                match.setTossWinner(tw);
                match.setTossDecision(td);
                changed = true;
            }
        }
        if (match.getWinner() == null && res.matchWinner() != null) {
            Team w = ProviderMatchImporter.teamNamed(res.matchWinner(), match.getHomeTeam(), match.getAwayTeam());
            if (w != null) {
                match.setWinner(w);
                changed = true;
            }
        }
        if (changed) {
            matches.save(match);
        }
    }

    private ScorecardResponse map(JsonNode data) {
        JsonNode scoreArr = data.path("score");
        JsonNode scArr = data.path("scorecard");
        List<InningsCard> innings = new ArrayList<>();

        for (int i = 0; i < scArr.size(); i++) {
            JsonNode inn = scArr.get(i);
            String label = text(inn, "inning");
            JsonNode matchingScore = findScoreLine(scoreArr, label, i);

            List<BattingRow> batting = new ArrayList<>();
            int batSum = 0;
            for (JsonNode b : inn.path("batting")) {
                String bName = text(b.path("batsman"), "name");
                if (bName == null) continue;
                String dismissal = text(b, "dismissal-text");
                if (dismissal == null) dismissal = text(b, "dismissal");
                int r = b.path("r").asInt(0);
                batSum += r;
                boolean notOut = dismissal != null && dismissal.toLowerCase().contains("not out");
                batting.add(new BattingRow(
                        bName,
                        dismissal == null ? "" : dismissal,
                        r,
                        b.path("b").asInt(0),
                        b.path("4s").asInt(0),
                        b.path("6s").asInt(0),
                        b.path("sr").asDouble(0.0),
                        notOut));
            }

            List<BowlingRow> bowling = new ArrayList<>();
            for (JsonNode bw : inn.path("bowling")) {
                String bwName = text(bw.path("bowler"), "name");
                if (bwName == null) continue;
                bowling.add(new BowlingRow(
                        bwName,
                        bw.path("o").isMissingNode() || bw.path("o").isNull() ? "0" : bw.path("o").asText(),
                        bw.path("m").asInt(0),
                        bw.path("r").asInt(0),
                        bw.path("w").asInt(0),
                        bw.path("eco").asDouble(0.0),
                        bw.path("wd").asInt(0),
                        bw.path("nb").asInt(0)));
            }

            Integer totalRuns = matchingScore != null && matchingScore.has("r") ? matchingScore.path("r").asInt() : null;
            Integer totalWkts = matchingScore != null && matchingScore.has("w") ? matchingScore.path("w").asInt() : null;
            String overs = matchingScore != null ? text(matchingScore, "o") : null;
            Integer extras = null;
            if (inn.path("extras").has("t")) {
                extras = inn.path("extras").path("t").asInt();
            } else if (totalRuns != null && totalRuns >= batSum) {
                extras = totalRuns - batSum;
            }
            if (label == null && matchingScore != null) label = text(matchingScore, "inning");
            innings.add(new InningsCard(label == null ? "Innings " + (i + 1) : label,
                    totalRuns == null ? batSum : totalRuns, totalWkts, overs, extras, batting, bowling));
        }

        return new ScorecardResponse(true, "CRICKETDATA", text(data, "status"),
                text(data, "tossWinner"), text(data, "tossChoice"), text(data, "matchWinner"),
                Instant.now(), null, innings);
    }

    private static JsonNode findScoreLine(JsonNode scoreArr, String inningLabel, int fallbackIdx) {
        if (!scoreArr.isArray() || scoreArr.isEmpty()) return null;
        if (inningLabel != null) {
            for (JsonNode s : scoreArr) {
                if (inningLabel.equalsIgnoreCase(text(s, "inning"))) return s;
            }
        }
        return fallbackIdx < scoreArr.size() ? scoreArr.get(fallbackIdx) : null;
    }

    private static String text(JsonNode n, String field) {
        if (n == null || n.isMissingNode() || n.isNull()) return null;
        JsonNode v = n.path(field);
        return v.isValueNode() && !v.isNull() && !v.asText().isBlank() ? v.asText().trim() : null;
    }
}
