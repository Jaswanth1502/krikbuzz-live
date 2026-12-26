package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.integration.cricket.CricketDataScorecardController.ScorecardResponse;
import com.krikbuzz.match.Match;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Saved scorecards of real matches ({@code provider_scorecards}). */
@Component
public class ScorecardStore {

    private static final Logger log = LoggerFactory.getLogger(ScorecardStore.class);
    /** Cards saved before the table existed are still read from here until they expire. */
    private static final String OLD_CACHE_PREFIX = "cricketdata:scorecard:";

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public ScorecardStore(JdbcTemplate jdbc, StringRedisTemplate redis, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.mapper = mapper;
    }

    public record SavedCard(boolean finalCard, Instant fetchedAt) {
    }

    public Optional<ScorecardResponse> find(Match match) {
        Optional<ScorecardResponse> saved = jdbc.queryForList(
                        "SELECT payload FROM provider_scorecards WHERE match_id = ?", String.class, match.getId())
                .stream().findFirst().flatMap(this::read);
        return saved.isPresent() ? saved : fromOldCache(match.getExternalId());
    }

    public void save(Match match, ScorecardResponse card) {
        try {
            jdbc.update("""
                    INSERT INTO provider_scorecards (match_id, payload, final_card, fetched_at) VALUES (?, ?, ?, ?)
                    ON CONFLICT (match_id) DO UPDATE SET payload = EXCLUDED.payload,
                        final_card = EXCLUDED.final_card, fetched_at = EXCLUDED.fetched_at
                    """, match.getId(), mapper.writeValueAsString(card), Boolean.TRUE.equals(card.finalCard()),
                    Timestamp.from(card.updatedAt()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Scorecard could not be written as JSON", e);
        }
    }

    /** What is saved, by match id. */
    public Map<Long, SavedCard> saved() {
        Map<Long, SavedCard> out = new HashMap<>();
        jdbc.query("SELECT match_id, final_card, fetched_at FROM provider_scorecards", rs -> {
            out.put(rs.getLong(1), new SavedCard(rs.getBoolean(2), rs.getTimestamp(3).toInstant()));
        });
        return out;
    }

    private Optional<ScorecardResponse> fromOldCache(String externalId) {
        if (externalId == null) return Optional.empty();
        try {
            return Optional.ofNullable(redis.opsForValue().get(OLD_CACHE_PREFIX + externalId)).flatMap(this::read);
        } catch (Exception e) {
            log.debug("Redis scorecard read skipped: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<ScorecardResponse> read(String json) {
        try {
            return Optional.of(mapper.readValue(json, ScorecardResponse.class));
        } catch (JsonProcessingException e) {
            log.warn("Saved scorecard is unreadable: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
