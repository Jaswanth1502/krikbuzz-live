package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.databind.JsonNode;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.integration.cricket.CricketDataScorecardController.BattingRow;
import com.krikbuzz.integration.cricket.CricketDataScorecardController.BowlingRow;
import com.krikbuzz.integration.cricket.CricketDataScorecardController.InningsCard;
import com.krikbuzz.integration.cricket.CricketDataScorecardController.ScorecardResponse;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.match.TossDecision;
import com.krikbuzz.team.Team;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/** Fetches {@code GET /match_scorecard?id=} for a real match, maps it and saves it. */
@Service
public class ScorecardService {

    private static final Logger log = LoggerFactory.getLogger(ScorecardService.class);
    /** Requests an admin refresh leaves for score updates while a followed match is being played. */
    static final int LIVE_SCORE_RESERVE = 10;

    private final MatchRepository matches;
    private final CricketDataProvider provider;
    private final CricketDataProperties props;
    private final CricketDataSyncStateStore stateStore;
    private final ScorecardStore store;
    private final CricketDataSyncService sync;
    private final ApiUsageService usage;
    private final Clock clock;

    public ScorecardService(MatchRepository matches, CricketDataProvider provider, CricketDataProperties props,
                            CricketDataSyncStateStore stateStore, ScorecardStore store,
                            CricketDataSyncService sync, ApiUsageService usage, Clock clock) {
        this.matches = matches;
        this.provider = provider;
        this.props = props;
        this.stateStore = stateStore;
        this.store = store;
        this.sync = sync;
        this.usage = usage;
        this.clock = clock;
    }

    /** Hits one scorecard costs: what CricketData itself last reported, or the configured value until it has. */
    public int cost() {
        Integer reported = stateStore.reportedScorecardCost();
        return Math.max(1, reported != null ? reported : props.scorecardCost());
    }

    /** How many admin refreshes today's CricketData requests still cover. The day ends at 00:00 UTC. */
    public record RefreshAllowance(int refreshesLeft, int cost, int keptForLiveScores, Instant resetsAt) {
    }

    public RefreshAllowance allowance() {
        int cost = cost();
        int kept = Math.max(sync.hasLiveOrImminentMatch() ? LIVE_SCORE_RESERVE : 0, sync.indiaProtectedRequests());
        // Score updates may only use the automatic budget, so while they need requests that is the ceiling here too.
        int free = usage.remaining(CricketDataClient.PROVIDER, kept > 0 ? props.automaticBudget() : props.dailyLimit()) - kept;
        Instant midnight = LocalDate.now(clock.withZone(ZoneOffset.UTC)).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        return new RefreshAllowance(Math.max(0, free) / cost, cost, kept, midnight);
    }

    /** Admin fetch, as often as today's requests allow. A saved final card cannot change, so it costs nothing. */
    public ScorecardResponse fetchForAdmin(String externalId) {
        Match match = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, externalId)
                .orElseThrow(() -> new ResourceNotFoundException("CricketData match", externalId));
        var saved = store.find(match).filter(c -> c.available() && Boolean.TRUE.equals(c.finalCard()));
        if (saved.isPresent()) return saved.get();
        RefreshAllowance left = allowance();
        if (left.refreshesLeft() == 0) {
            throw new CricketDataException(CricketDataException.Kind.QUOTA_EXHAUSTED, left.keptForLiveScores() > 0
                    ? "No scorecard refreshes left today. The remaining CricketData requests are kept for live scores."
                    : "Today's CricketData requests are used up.");
        }
        return fetch(match, CricketProvider.RequestPriority.MANUAL);
    }

    /** Fetches and saves one card. An empty answer from CricketData never replaces a saved card. */
    ScorecardResponse fetch(Match match, CricketProvider.RequestPriority priority) {
        CricketDataClient.Envelope env = provider.scorecard(match.getExternalId(), priority, cost());
        if (env.hitsUsed() != null && env.hitsUsed() > 0) stateStore.saveReportedScorecardCost(env.hitsUsed());
        JsonNode data = env.data();
        if (data == null || data.isMissingNode() || data.isNull() || data.isEmpty()) {
            throw new CricketDataException(CricketDataException.Kind.BAD_RESPONSE,
                    "CricketData returned no scorecard for that match");
        }
        if (!data.path("scorecard").isArray() || data.path("scorecard").isEmpty()) {
            return store.find(match).orElseGet(() -> new ScorecardResponse(false, "CRICKETDATA", text(data, "status"),
                    text(data, "tossWinner"), text(data, "tossChoice"), text(data, "matchWinner"), clock.instant(),
                    "CricketData does not have batting and bowling figures for this match yet.", null, List.of()));
        }
        boolean finalCard = match.getStatus() == MatchStatus.COMPLETED && data.path("matchEnded").asBoolean(true);
        ScorecardResponse res = map(data, finalCard);
        store.save(match, res);
        try {
            enrichMatchMetadata(match, res);
        } catch (RuntimeException e) {
            // the card is saved; toss and winner are filled in by the next refresh
            log.warn("Could not save toss/winner from the scorecard of match {}: {}", match.getId(), e.getMessage());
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

    private ScorecardResponse map(JsonNode data, boolean finalCard) {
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
                clock.instant(), null, finalCard, innings);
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
