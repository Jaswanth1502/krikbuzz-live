package com.krikbuzz.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.Set;

/**
 * Minimal Gemini REST client: {@code POST {baseUrl}/models/{model}:generateContent} with the key in the
 * {@code x-goog-api-key} header (never in the URL, never logged).
 */
@Component
public class GeminiClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiClient.class);
    private static final Set<String> OK_FINISH = Set.of("STOP", "MAX_TOKENS");

    private final GeminiProperties props;
    private final ObjectMapper mapper;
    private final RestClient http;

    public GeminiClient(GeminiProperties props, ObjectMapper mapper, RestClient.Builder builder) {
        this.props = props;
        this.mapper = mapper;
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(props.connectTimeout());
        rf.setReadTimeout(props.readTimeout());
        this.http = builder.baseUrl(props.baseUrl()).requestFactory(rf).build();
    }

    public boolean isConfigured() {
        return props.isConfigured();
    }

    public String model() {
        return props.model();
    }

    public record Result(String text, String finishReason, String modelVersion, Integer promptTokens,
                         Integer outputTokens) {
    }

    /**
     * @param jsonOutput ask for {@code application/json} output (used for moderation verdicts)
     */
    public Result generate(String systemInstruction, String prompt, int maxOutputTokens, boolean jsonOutput) {
        if (!props.isConfigured()) {
            throw new AiException(AiException.Kind.NOT_CONFIGURED, "AI features are not configured (GEMINI_API_KEY)");
        }
        String body = requestBody(systemInstruction, prompt, maxOutputTokens, jsonOutput);
        AiException last = null;
        for (int attempt = 0; attempt <= props.maxRetries(); attempt++) {
            try {
                return parse(call(body));
            } catch (AiException e) {
                if (e.kind() != AiException.Kind.TRANSIENT) throw e;
                last = e;
                log.warn("Gemini attempt {} failed: {}", attempt + 1, e.getMessage());
            }
        }
        throw last;
    }

    String requestBody(String system, String prompt, int maxOutputTokens, boolean json) {
        ObjectNode root = mapper.createObjectNode();
        root.putObject("systemInstruction").putArray("parts").addObject().put("text", system);
        ArrayNode contents = root.putArray("contents");
        ObjectNode user = contents.addObject();
        user.put("role", "user");
        user.putArray("parts").addObject().put("text", prompt);
        ObjectNode cfg = root.putObject("generationConfig");
        cfg.put("temperature", props.temperature());
        // Gemini 3 models count thinking tokens against maxOutputTokens; without headroom answers get cut off
        cfg.put("maxOutputTokens", maxOutputTokens + Math.max(0, props.thinkingTokenHeadroom()));
        if (props.thinkingLevel() != null && !props.thinkingLevel().isBlank()) {
            cfg.putObject("thinkingConfig").put("thinkingLevel", props.thinkingLevel().trim());
        }
        if (json) cfg.put("responseMimeType", "application/json");
        return root.toString();
    }

    private String call(String body) {
        try {
            return http.post()
                    .uri("/models/{model}:generateContent", props.model())
                    .header("x-goog-api-key", props.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            int s = e.getStatusCode().value();
            if (s == 401 || s == 403) throw new AiException(AiException.Kind.AUTH_FAILED, "Gemini rejected the API key");
            if (s == 429) throw new AiException(AiException.Kind.RATE_LIMITED, "Gemini quota or rate limit reached");
            if (s >= 500) throw new AiException(AiException.Kind.TRANSIENT, "Gemini HTTP " + s);
            if (s == 404) throw new AiException(AiException.Kind.BAD_RESPONSE, "Gemini model '" + props.model() + "' not found");
            throw new AiException(AiException.Kind.BAD_RESPONSE, "Gemini HTTP " + s);
        } catch (ResourceAccessException e) {
            throw new AiException(AiException.Kind.TRANSIENT, "Gemini unreachable: " + e.getClass().getSimpleName());
        } catch (RestClientException e) {
            // e.g. the read timing out while the body is being extracted (seen live under Gemini load)
            throw new AiException(AiException.Kind.TRANSIENT, "Gemini response failed: " + e.getClass().getSimpleName());
        }
    }

    /** A reply cut off by the token limit ends at its last full sentence, or is marked with an ellipsis. */
    static String trimToSentence(String text) {
        int end = Math.max(text.lastIndexOf(". "), Math.max(text.lastIndexOf("! "), text.lastIndexOf("? ")));
        if (text.endsWith(".") || text.endsWith("!") || text.endsWith("?")) return text;
        if (end >= text.length() / 3) return text.substring(0, end + 1);
        return text + "…";
    }

    Result parse(String body) {
        JsonNode root;
        try {
            root = mapper.readTree(body == null ? "" : body);
        } catch (Exception e) {
            throw new AiException(AiException.Kind.BAD_RESPONSE, "Gemini returned invalid JSON");
        }
        if (root == null || !root.isObject()) throw new AiException(AiException.Kind.BAD_RESPONSE, "Empty Gemini response");
        String blockReason = root.path("promptFeedback").path("blockReason").asText("");
        if (!blockReason.isEmpty()) throw new AiException(AiException.Kind.BLOCKED, "Request blocked by safety filters");
        JsonNode cand = root.path("candidates").path(0);
        String finish = cand.path("finishReason").asText("");
        StringBuilder text = new StringBuilder();
        cand.path("content").path("parts").forEach(p -> {
            if (p.has("text") && !p.path("thought").asBoolean(false)) text.append(p.get("text").asText());
        });
        if (!finish.isEmpty() && !OK_FINISH.contains(finish)) {
            throw new AiException(AiException.Kind.BLOCKED, "Response withheld (" + finish + ")");
        }
        if (text.isEmpty()) throw new AiException(AiException.Kind.BAD_RESPONSE, "Gemini returned no text");
        JsonNode usage = root.path("usageMetadata");
        String out = text.toString().strip();
        if ("MAX_TOKENS".equals(finish)) out = trimToSentence(out);
        return new Result(out, finish, root.path("modelVersion").asText(props.model()),
                usage.path("promptTokenCount").isInt() ? usage.get("promptTokenCount").asInt() : null,
                usage.path("candidatesTokenCount").isInt() ? usage.get("candidatesTokenCount").asInt() : null);
    }
}
