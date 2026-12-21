package com.krikbuzz.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeminiClientTest {

    static GeminiStub stub;
    final ObjectMapper mapper = new ObjectMapper();

    @BeforeAll
    static void start() throws Exception {
        stub = new GeminiStub();
    }

    @AfterAll
    static void stop() {
        stub.close();
    }

    @BeforeEach
    void reset() {
        stub.reset();
    }

    GeminiClient client(String key, int retries) {
        var props = new GeminiProperties(stub.baseUrl(), key, "gemini-test", Duration.ofSeconds(2), Duration.ofSeconds(3),
                retries, 0.5, false, false, 10);
        return new GeminiClient(props, mapper, RestClient.builder());
    }

    @Test
    void sendsDocumentedRequestShapeWithKeyInHeaderOnly() throws Exception {
        stub.enqueue(200, GeminiStub.text("Kohli drives for four.", "STOP"));
        var r = client("secret-test-key", 0).generate("SYS", "PROMPT", 99, true);

        assertThat(r.text()).isEqualTo("Kohli drives for four.");
        assertThat(r.modelVersion()).isEqualTo("stub-model");
        assertThat(r.promptTokens()).isEqualTo(120);
        var req = stub.requests.getFirst();
        assertThat(req.method()).isEqualTo("POST");
        assertThat(req.path()).isEqualTo("/v1beta/models/gemini-test:generateContent");
        assertThat(req.apiKeyHeader()).isEqualTo("secret-test-key");
        assertThat(req.query()).isNull(); // key never in the URL
        JsonNode body = mapper.readTree(req.body());
        assertThat(body.at("/systemInstruction/parts/0/text").asText()).isEqualTo("SYS");
        assertThat(body.at("/contents/0/role").asText()).isEqualTo("user");
        assertThat(body.at("/contents/0/parts/0/text").asText()).isEqualTo("PROMPT");
        assertThat(body.at("/generationConfig/maxOutputTokens").asInt()).isEqualTo(99);
        assertThat(body.at("/generationConfig/responseMimeType").asText()).isEqualTo("application/json");
    }

    @Test
    void notConfiguredNeverCallsOut() {
        assertThatThrownBy(() -> client("", 0).generate("s", "p", 10, false))
                .isInstanceOfSatisfying(AiException.class, e -> assertThat(e.kind()).isEqualTo(AiException.Kind.NOT_CONFIGURED));
        assertThat(stub.requests).isEmpty();
    }

    @Test
    void safetyBlocksAreReported() {
        stub.enqueue(200, "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}");
        assertKind(AiException.Kind.BLOCKED);
        stub.enqueue(200, GeminiStub.text("partial", "SAFETY"));
        assertKind(AiException.Kind.BLOCKED);
    }

    @Test
    void httpErrorsAreClassifiedAndKeyIsNotLeaked() {
        stub.enqueue(429, "{\"error\":{\"code\":429}}");
        assertKind(AiException.Kind.RATE_LIMITED);
        stub.enqueue(403, "{\"error\":{\"code\":403}}");
        assertThatThrownBy(() -> client("secret-test-key", 0).generate("s", "p", 10, false))
                .isInstanceOfSatisfying(AiException.class, e -> {
                    assertThat(e.kind()).isEqualTo(AiException.Kind.AUTH_FAILED);
                    assertThat(e.getMessage()).doesNotContain("secret-test-key");
                });
        stub.enqueue(200, "not json");
        assertKind(AiException.Kind.BAD_RESPONSE);
        stub.enqueue(200, "{\"candidates\":[{\"content\":{\"parts\":[]},\"finishReason\":\"STOP\"}]}");
        assertKind(AiException.Kind.BAD_RESPONSE);
    }

    @Test
    void retriesTransientFailuresOnly() {
        stub.enqueue(503, "{}");
        stub.enqueue(200, GeminiStub.text("ok", "STOP"));
        assertThat(client("k", 1).generate("s", "p", 10, false).text()).isEqualTo("ok");
        assertThat(stub.requests).hasSize(2);

        stub.reset();
        stub.enqueue(400, "{}");
        stub.enqueue(200, GeminiStub.text("never", "STOP"));
        assertThatThrownBy(() -> client("k", 1).generate("s", "p", 10, false)).isInstanceOf(AiException.class);
        assertThat(stub.requests).hasSize(1);
    }

    @Test
    void thoughtPartsAreSkippedAndMaxTokensAccepted() {
        stub.enqueue(200, """
                {"candidates":[{"content":{"parts":[{"text":"thinking...","thought":true},{"text":"Answer"}]},
                 "finishReason":"MAX_TOKENS"}]}""");
        assertThat(client("k", 0).generate("s", "p", 10, false).text()).isEqualTo("Answer");
    }

    private void assertKind(AiException.Kind kind) {
        assertThatThrownBy(() -> client("k", 0).generate("s", "p", 10, false))
                .isInstanceOfSatisfying(AiException.class, e -> assertThat(e.kind()).isEqualTo(kind));
    }
}
