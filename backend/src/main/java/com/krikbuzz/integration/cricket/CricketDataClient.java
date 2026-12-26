package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.util.Map;

/**
 * Low-level HTTP client for CricketData. Handles timeouts, retries for transient failures, the daily request
 * budget and the {status, reason, data, info} envelope. It never logs the API key.
 */
@Component
public class CricketDataClient {

    static final String PROVIDER = "CRICKETDATA";
    private static final Logger log = LoggerFactory.getLogger(CricketDataClient.class);

    private final CricketDataProperties props;
    private final ApiUsageService usage;
    private final ObjectMapper mapper;
    private final RestClient http;

    public CricketDataClient(CricketDataProperties props, ApiUsageService usage, ObjectMapper mapper,
                             RestClient.Builder builder) {
        this.props = props;
        this.usage = usage;
        this.mapper = mapper;
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(props.connectTimeout());
        rf.setReadTimeout(props.readTimeout());
        this.http = builder.baseUrl(props.baseUrl()).requestFactory(rf).build();
    }

    public boolean isConfigured() {
        return props.isConfigured();
    }

    /**
     * Calls {@code GET {baseUrl}/{endpoint}?apikey=…&params} and returns the parsed envelope.
     *
     * @param budget the daily request ceiling for this call (automatic polling uses a lower one than admins)
     */
    public Envelope get(String endpoint, Map<String, String> params, int budget) {
        return get(endpoint, params, budget, 1);
    }

    /**
     * Calls {@code GET {baseUrl}/{endpoint}?apikey=…&params} and returns the parsed envelope,
     * reserving {@code cost} hits against the daily budget (e.g. 10 for {@code match_scorecard}).
     */
    public Envelope get(String endpoint, Map<String, String> params, int budget, int cost) {
        if (!props.isConfigured()) {
            throw new CricketDataException(CricketDataException.Kind.NOT_CONFIGURED,
                    "CricketData API key is not configured (set CRICKETDATA_API_KEY)");
        }
        CricketDataException last = null;
        int retries = cost > 1 ? 0 : props.maxRetries(); // a retry of an expensive call could cost a third of the day
        for (int attempt = 0; attempt <= retries; attempt++) {
            if (attempt > 0) sleep(props.retryBackoff().multipliedBy(1L << (attempt - 1)).toMillis());
            if (!usage.tryReserveCost(PROVIDER, cost, budget)) {
                throw new CricketDataException(CricketDataException.Kind.QUOTA_EXHAUSTED,
                        "Daily CricketData request budget (" + budget + ") is used up");
            }
            try {
                Envelope env = parse(call(endpoint, params));
                usage.recordProviderCounters(PROVIDER, env.hitsToday(), env.hitsLimit());
                return env;
            } catch (CricketDataException e) {
                if (!e.retryable()) throw e;
                last = e;
                log.warn("CricketData {} attempt {} failed: {}", endpoint, attempt + 1, e.getMessage());
            }
        }
        throw last;
    }

    private String call(String endpoint, Map<String, String> params) {
        try {
            return http.get().uri(b -> {
                        b.path("/" + endpoint).queryParam("apikey", props.apiKey());
                        params.forEach(b::queryParam);
                        return b.build();
                    })
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            HttpStatusCode s = e.getStatusCode();
            if (s.value() == 401 || s.value() == 403) {
                throw new CricketDataException(CricketDataException.Kind.AUTH_FAILED, "CricketData rejected the API key");
            }
            if (s.value() == 429) {
                throw new CricketDataException(CricketDataException.Kind.RATE_LIMITED, "CricketData rate limit reached");
            }
            if (s.is5xxServerError()) {
                throw new CricketDataException(CricketDataException.Kind.TRANSIENT, "CricketData HTTP " + s.value());
            }
            throw new CricketDataException(CricketDataException.Kind.PROVIDER_ERROR, "CricketData HTTP " + s.value());
        } catch (ResourceAccessException e) {
            throw new CricketDataException(CricketDataException.Kind.TRANSIENT,
                    "CricketData unreachable: " + e.getClass().getSimpleName(), e);
        }
    }

    Envelope parse(String body) {
        JsonNode root;
        try {
            root = mapper.readTree(body == null ? "" : body);
        } catch (IOException e) {
            throw new CricketDataException(CricketDataException.Kind.BAD_RESPONSE, "CricketData returned invalid JSON", e);
        }
        if (root == null || !root.isObject()) {
            throw new CricketDataException(CricketDataException.Kind.BAD_RESPONSE, "CricketData returned an empty body");
        }
        String status = root.path("status").asText("");
        if (!"success".equalsIgnoreCase(status)) {
            String reason = root.path("reason").asText("unknown reason");
            String r = reason.toLowerCase();
            // Observed live (2026-12-21): a bad key returns HTTP 200 with reason "Subscription invalid".
            CricketDataException.Kind kind = r.contains("api key") || r.contains("subscription") || r.contains("apikey")
                    ? CricketDataException.Kind.AUTH_FAILED
                    : r.contains("limit") ? CricketDataException.Kind.RATE_LIMITED
                    : CricketDataException.Kind.PROVIDER_ERROR;
            throw new CricketDataException(kind, "CricketData failure: " + reason);
        }
        JsonNode info = root.path("info");
        return new Envelope(root.path("data"), intOrNull(info, "hitsToday"), intOrNull(info, "hitsLimit"),
                intOrNull(info, "totalRows"), intOrNull(info, "hitsUsed"));
    }

    private static Integer intOrNull(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.canConvertToInt() ? v.asInt() : null;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CricketDataException(CricketDataException.Kind.TRANSIENT, "Interrupted while retrying", e);
        }
    }

    public record Envelope(JsonNode data, Integer hitsToday, Integer hitsLimit, Integer totalRows, Integer hitsUsed) {
        public Envelope(JsonNode data, Integer hitsToday, Integer hitsLimit, Integer totalRows) {
            this(data, hitsToday, hitsLimit, totalRows, null);
        }
    }
}
