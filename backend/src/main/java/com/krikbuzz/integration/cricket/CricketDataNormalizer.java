package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.databind.JsonNode;
import com.krikbuzz.match.MatchFormat;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Maps CricketData match objects to {@link ProviderMatch}. Field names follow the published schema:
 * id, name, matchType, status, venue, dateTimeGMT, teams[], score[{r, w, o, inning}], and, when present,
 * matchStarted / matchEnded, and (match_info only) tossWinner, tossChoice, matchWinner. Unknown or missing fields become nulls; nothing is guessed.
 */
@Component
public class CricketDataNormalizer {

    public ProviderMatch normalize(JsonNode m) {
        return normalize(m, null, null);
    }

    public ProviderMatch normalize(JsonNode m, String fallbackSeriesId, String fallbackSeriesName) {
        String id = text(m, "id");
        if (id == null) {
            throw new CricketDataException(CricketDataException.Kind.BAD_RESPONSE, "Match without id in CricketData payload");
        }
        List<String> teams = new ArrayList<>();
        m.path("teams").forEach(t -> {
            if (t.isTextual() && !t.asText().isBlank()) teams.add(t.asText().trim());
        });
        List<ProviderMatch.InningsScore> scores = new ArrayList<>();
        m.path("score").forEach(s -> scores.add(new ProviderMatch.InningsScore(
                text(s, "inning"), s.path("r").asInt(0), s.path("w").asInt(0), text(s, "o"))));
        List<ProviderMatch.TeamInfo> teamInfo = new ArrayList<>();
        m.path("teamInfo").forEach(ti -> {
            String tName = text(ti, "name");
            if (tName != null) {
                teamInfo.add(new ProviderMatch.TeamInfo(tName, text(ti, "shortname"), text(ti, "img")));
            }
        });
        String matchName = text(m, "name");
        String matchType = text(m, "matchType");
        MatchFormat fmt = matchType != null ? format(matchType) : inferFormatFromName(matchName);
        String seriesId = text(m, "series_id");
        if (seriesId == null) seriesId = fallbackSeriesId;
        String seriesName = seriesNameFrom(matchName);
        if (seriesName == null) seriesName = fallbackSeriesName;
        return new ProviderMatch(CricketDataClient.PROVIDER, id, matchName, fmt,
                text(m, "status"), text(m, "venue"), gmt(text(m, "dateTimeGMT")), List.copyOf(teams),
                List.copyOf(scores), bool(m, "matchStarted"), bool(m, "matchEnded"),
                text(m, "tossWinner"), text(m, "tossChoice"), text(m, "matchWinner"),
                seriesId, seriesName, List.copyOf(teamInfo));
    }

    static MatchFormat inferFormatFromName(String matchName) {
        if (matchName == null) return MatchFormat.CUSTOM;
        String lower = matchName.toLowerCase(Locale.ROOT);
        if (lower.matches(".*\\bt20i?\\b.*")) return MatchFormat.T20;
        if (lower.matches(".*\\bodi\\b.*")) return MatchFormat.ODI;
        if (lower.matches(".*\\btest\\b.*")) return MatchFormat.TEST;
        return MatchFormat.CUSTOM;
    }

    /**
     * Extracts the tournament/series name from CricketData's match title, e.g.:
     * "Services vs Haryana, Group B, Vijay Hazare Trophy Elite 2026-27" -> "Vijay Hazare Trophy Elite 2026-27"
     * "Thailand vs Uzbekistan, 3rd T20I, Uzbekistan tour of Thailand, 2026" -> "Uzbekistan tour of Thailand, 2026"
     */
    static String seriesNameFrom(String matchName) {
        if (matchName == null) return null;
        String[] parts = matchName.split(",", 3);
        if (parts.length == 3 && !parts[2].isBlank()) return parts[2].trim();
        if (parts.length == 2 && !parts[1].isBlank()) return parts[1].trim();
        return null;
    }

    static MatchFormat format(String matchType) {
        if (matchType == null) return MatchFormat.CUSTOM;
        return switch (matchType.toLowerCase(Locale.ROOT)) {
            case "t20", "t20i", "it20" -> MatchFormat.T20;
            case "odi", "od", "list a" -> MatchFormat.ODI;
            case "test", "fc", "first-class" -> MatchFormat.TEST;
            default -> MatchFormat.CUSTOM;
        };
    }

    /** dateTimeGMT is documented as GMT without an offset, e.g. "2026-12-21T14:00:00". */
    static Instant gmt(String value) {
        if (value == null) return null;
        try {
            return value.endsWith("Z") ? Instant.parse(value) : LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isValueNode() && !v.isNull() && !v.asText().isBlank() ? v.asText().trim() : null;
    }

    private static Boolean bool(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isBoolean() ? v.asBoolean() : null;
    }
}
