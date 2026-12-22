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
        return new ProviderMatch(CricketDataClient.PROVIDER, id, text(m, "name"), format(text(m, "matchType")),
                text(m, "status"), text(m, "venue"), gmt(text(m, "dateTimeGMT")), List.copyOf(teams),
                List.copyOf(scores), bool(m, "matchStarted"), bool(m, "matchEnded"),
                text(m, "tossWinner"), text(m, "tossChoice"), text(m, "matchWinner"));
    }

    static MatchFormat format(String matchType) {
        if (matchType == null) return MatchFormat.CUSTOM;
        return switch (matchType.toLowerCase(Locale.ROOT)) {
            case "t20", "t20i" -> MatchFormat.T20;
            case "odi" -> MatchFormat.ODI;
            case "test" -> MatchFormat.TEST;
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
