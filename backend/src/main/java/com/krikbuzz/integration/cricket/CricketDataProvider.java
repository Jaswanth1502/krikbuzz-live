package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** CricketData adapter: client + cache + normalizer. All users share these cached results. */
@Component
public class CricketDataProvider implements CricketProvider {

    private final CricketDataClient client;
    private final CricketDataNormalizer normalizer;
    private final CricketDataProperties props;
    private final TtlCache<List<ProviderMatch>> listCache;
    private final TtlCache<ProviderMatch> matchCache;

    public CricketDataProvider(CricketDataClient client, CricketDataNormalizer normalizer, CricketDataProperties props,
                               Clock clock) {
        this.client = client;
        this.normalizer = normalizer;
        this.props = props;
        this.listCache = new TtlCache<>(clock);
        this.matchCache = new TtlCache<>(clock);
    }

    @Override
    public String name() {
        return CricketDataClient.PROVIDER;
    }

    @Override
    public boolean isAvailable() {
        return client.isConfigured();
    }

    /** {@code GET /currentMatches} (first page, 25 rows). */
    @Override
    public List<ProviderMatch> currentMatches(RequestPriority priority) {
        return fetchList("currentMatches", "current", priority);
    }

    /** {@code GET /matches} (first page, 25 rows — includes upcoming, international, and recent matches). */
    public List<ProviderMatch> allMatches(RequestPriority priority) {
        return fetchList("matches", "all", priority);
    }

    private List<ProviderMatch> fetchList(String endpoint, String cacheKey, RequestPriority priority) {
        Optional<List<ProviderMatch>> cached = listCache.get(cacheKey);
        if (cached.isPresent()) return cached.get();
        JsonNode data = client.get(endpoint, Map.of("offset", "0"), budget(priority)).data();
        List<ProviderMatch> result = new ArrayList<>();
        data.forEach(m -> result.add(normalizer.normalize(m)));
        List<ProviderMatch> immutable = List.copyOf(result);
        listCache.put(cacheKey, immutable, props.currentMatchesCacheTtl());
        return immutable;
    }

    /** {@code GET /match_info?id=}. */
    @Override
    public Optional<ProviderMatch> match(String externalId, RequestPriority priority) {
        Optional<ProviderMatch> cached = matchCache.get(externalId);
        if (cached.isPresent()) return cached;
        JsonNode data = client.get("match_info", Map.of("id", externalId), budget(priority)).data();
        if (data == null || data.isMissingNode() || data.isNull() || data.isEmpty()) return Optional.empty();
        ProviderMatch m = normalizer.normalize(data);
        matchCache.put(externalId, m, props.matchInfoCacheTtl());
        return Optional.of(m);
    }

    /** {@code GET /series?offset=&search=}. */
    public SeriesPage searchSeries(String search, int offset, RequestPriority priority) {
        var env = client.get("series", Map.of("search", search, "offset", String.valueOf(offset)), budget(priority));
        List<SeriesSelector.SeriesSummary> list = new ArrayList<>();
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        env.data().forEach(n -> {
            String id = n.path("id").asText(null);
            String name = n.path("name").asText(null);
            if (id != null && !id.isBlank() && name != null && !name.isBlank()) {
                list.add(SeriesSelector.summary(
                        id, name,
                        n.path("startDate").isNull() ? null : n.path("startDate").asText(null),
                        n.path("endDate").isNull() ? null : n.path("endDate").asText(null),
                        today));
            }
        });
        int totalRows = env.totalRows() != null ? env.totalRows() : list.size();
        return new SeriesPage(List.copyOf(list), totalRows);
    }

    public record SeriesPage(List<SeriesSelector.SeriesSummary> series, int totalRows) {
    }

    /** {@code GET /series_info?id=}. Uses {@code data.matchList}. */
    public List<ProviderMatch> seriesInfo(String seriesId, String fallbackSeriesName, RequestPriority priority) {
        JsonNode data = client.get("series_info", Map.of("id", seriesId), budget(priority)).data();
        JsonNode matchList = data == null ? null : data.path("matchList");
        if (matchList == null || !matchList.isArray()) return List.of();
        List<ProviderMatch> out = new ArrayList<>();
        matchList.forEach(m -> out.add(normalizer.normalize(m, seriesId, fallbackSeriesName)));
        return List.copyOf(out);
    }

    /** {@code GET /cricScore}: single short list of live, upcoming, and finished matches with scores. */
    public List<CricScoreParser.CricScoreEntry> cricScore(RequestPriority priority) {
        JsonNode data = client.get("cricScore", Map.of(), budget(priority)).data();
        return CricScoreParser.parseAll(data);
    }

    /** {@code GET /match_scorecard?id=} (raw data node). Reserves real hit cost ({@code props.scorecardCost()}). */
    public Optional<JsonNode> scorecardData(String externalId, RequestPriority priority) {
        JsonNode data = client.get("match_scorecard", Map.of("id", externalId),
                budget(priority), Math.max(1, props.scorecardCost())).data();
        if (data == null || data.isMissingNode() || data.isNull() || data.isEmpty()) return Optional.empty();
        return Optional.of(data);
    }

    public void clearCache() {
        listCache.clear();
        matchCache.clear();
    }

    private int budget(RequestPriority priority) {
        return priority == RequestPriority.MANUAL ? props.dailyLimit() : props.automaticBudget();
    }
}
