package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure parser for CricketData's {@code /cricScore} payload.
 * Handles single-innings scores ({@code "169/5 (16.3)"}) and two-innings Test scores separated by {@code &amp;}
 * ({@code "250/10 (78.2) &amp; 120/3 (35)"}). Unparseable score strings are skipped with a warning.
 */
public final class CricScoreParser {

    private static final Logger log = LoggerFactory.getLogger(CricScoreParser.class);

    // Matches "169/5 (16.3)", "169/5 (16)", "169 (16.3)"
    private static final Pattern SCORE_PART = Pattern.compile("^\\s*(\\d+)(?:\\s*/\\s*(\\d+))?\\s*(?:\\(\\s*([0-9.]+)\\s*(?:ov|overs?)?\\s*\\))?\\s*$");
    private static final Pattern TEAM_CODE = Pattern.compile("\\s*\\[[^\\]]*]\\s*$");

    private CricScoreParser() {
    }

    public record CricScoreEntry(
            String externalId,
            String team1,
            String team2,
            String seriesName,
            String statusText,
            String matchState,
            List<ProviderMatch.InningsScore> scores,
            Boolean started,
            Boolean ended) {
    }

    public static List<CricScoreEntry> parseAll(JsonNode data) {
        List<CricScoreEntry> out = new ArrayList<>();
        if (data == null || !data.isArray()) return out;
        for (JsonNode n : data) {
            CricScoreEntry e = parseOne(n);
            if (e != null) out.add(e);
        }
        return out;
    }

    public static CricScoreEntry parseOne(JsonNode n) {
        String id = text(n, "id");
        if (id == null) return null;
        String t1 = cleanTeam(text(n, "t1"));
        String t2 = cleanTeam(text(n, "t2"));
        String t1s = text(n, "t1s");
        String t2s = text(n, "t2s");
        String ms = text(n, "ms");
        String statusText = text(n, "status");
        String series = text(n, "series");

        List<ProviderMatch.InningsScore> scores = new ArrayList<>();
        if (t1 != null && t1s != null) {
            scores.addAll(parseTeamScores(t1, t1s, id));
        }
        if (t2 != null && t2s != null) {
            scores.addAll(parseTeamScores(t2, t2s, id));
        }

        Boolean started = null;
        Boolean ended = null;
        if (ms != null) {
            switch (ms.toLowerCase(Locale.ROOT)) {
                case "result" -> { started = true; ended = true; }
                case "live" -> { started = true; ended = false; }
                case "fixture" -> {
                    // Observed live: Day 1 Stumps of AUS vs NZ Test returned ms="fixture" with t1s="81/3 (29)".
                    if (!scores.isEmpty()) {
                        started = true;
                        ended = false;
                    } else {
                        started = false;
                        ended = false;
                    }
                }
                default -> { }
            }
        }
        return new CricScoreEntry(id, t1, t2, series, statusText, ms, List.copyOf(scores), started, ended);
    }

    public static List<ProviderMatch.InningsScore> parseTeamScores(String teamName, String raw, String matchId) {
        List<ProviderMatch.InningsScore> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) return out;
        String[] parts = raw.split("&");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            if (part.isEmpty()) continue;
            Matcher m = SCORE_PART.matcher(part);
            if (!m.matches()) {
                log.warn("Skipping unparseable cricScore '{}' for match {} ({})", part, matchId, teamName);
                continue;
            }
            int runs = Integer.parseInt(m.group(1));
            int wickets = m.group(2) != null ? Integer.parseInt(m.group(2)) : 10;
            String overs = m.group(3) != null ? m.group(3) : "";
            out.add(new ProviderMatch.InningsScore(teamName + " Inning " + (i + 1), runs, wickets, overs));
        }
        return out;
    }

    public static String cleanTeam(String raw) {
        if (raw == null) return null;
        String cleaned = TEAM_CODE.matcher(raw).replaceFirst("").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isValueNode() && !v.isNull() && !v.asText().isBlank() ? v.asText().trim() : null;
    }
}
