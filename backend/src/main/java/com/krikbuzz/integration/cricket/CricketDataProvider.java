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

    /** {@code GET /match_scorecard?id=} (raw data node). Cached externally by the scorecard controller in Redis. */
    public Optional<JsonNode> scorecardData(String externalId, RequestPriority priority) {
        JsonNode data = client.get("match_scorecard", Map.of("id", externalId), budget(priority)).data();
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
