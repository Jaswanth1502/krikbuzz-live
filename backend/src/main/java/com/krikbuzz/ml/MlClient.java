package com.krikbuzz.ml;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.Map;

/** Calls the ML service ({@code ml-service/app/main.py}). */
@Component
public class MlClient {

    private final MlProperties props;
    private final RestClient http;

    public MlClient(MlProperties props, RestClient.Builder builder) {
        this.props = props;
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(props.connectTimeout());
        rf.setReadTimeout(props.readTimeout());
        this.http = props.isEnabled() ? builder.baseUrl(props.baseUrl()).requestFactory(rf).build() : null;
    }

    public boolean isEnabled() {
        return http != null;
    }

    public record WinProbability(double battingTeamWinProbability, String modelVersion, boolean evaluated) {
    }

    public static class MlUnavailableException extends RuntimeException {
        private final boolean temporary;

        public MlUnavailableException(String message) {
            this(message, false);
        }

        public MlUnavailableException(String message, boolean temporary) {
            super(message);
            this.temporary = temporary;
        }

        /** True when the service may answer soon, for example while a free host wakes it up. */
        public boolean temporary() {
            return temporary;
        }
    }

    public record Projection(String metric, double expected, double testMae, String modelVersion) {
    }

    public Projection batterProjection(int battingPosition, java.util.List<Map<String, Object>> history) {
        return projection("/v1/player-performance/batter", Map.of("battingPosition", battingPosition, "history", history));
    }

    public Projection bowlerProjection(java.util.List<Map<String, Object>> history) {
        return projection("/v1/player-performance/bowler", Map.of("history", history));
    }

    private Projection projection(String path, Map<String, Object> body) {
        if (http == null) throw new MlUnavailableException("ML service is not configured (ML_SERVICE_URL)");
        try {
            JsonNode r = http.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class);
            if (r == null || !r.path("expected").isNumber()) throw new MlUnavailableException("ML service returned an unexpected response");
            return new Projection(r.path("metric").asText(), r.get("expected").asDouble(), r.path("testMae").asDouble(),
                    r.path("modelVersion").asText());
        } catch (RestClientException e) {
            throw failed(e);
        }
    }

    public WinProbability winProbability(int innings, int runs, int wickets, int legalBalls, Integer target) {
        return winProbability(innings, runs, wickets, legalBalls, target, false);
    }

    public WinProbability winProbability(int innings, int runs, int wickets, int legalBalls, Integer target,
                                         boolean women) {
        if (http == null) throw new MlUnavailableException("ML service is not configured (ML_SERVICE_URL)");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("innings", innings);
        body.put("runs", runs);
        body.put("wickets", wickets);
        body.put("legalBalls", legalBalls);
        if (target != null) body.put("target", target);
        if (women) body.put("gender", "female");
        try {
            JsonNode r = http.post().uri("/v1/win-probability").contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(JsonNode.class);
            if (r == null || !r.path("battingTeamWinProbability").isNumber()) {
                throw new MlUnavailableException("ML service returned an unexpected response");
            }
            return new WinProbability(r.get("battingTeamWinProbability").asDouble(), r.path("modelVersion").asText(),
                    r.path("evaluated").asBoolean(false));
        } catch (RestClientException e) {
            throw failed(e);
        }
    }

    private static MlUnavailableException failed(RestClientException e) {
        boolean refused = e instanceof RestClientResponseException r && r.getStatusCode().is4xxClientError()
                && r.getStatusCode().value() != 429;
        return new MlUnavailableException("ML service call failed: " + e.getClass().getSimpleName(), !refused);
    }
}
