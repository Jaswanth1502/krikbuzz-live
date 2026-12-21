package com.krikbuzz.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.chat.ChatMessageRepository;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.team.TeamRepository;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import com.krikbuzz.support.StompTestClient;
import com.krikbuzz.support.TestUsers;
import com.krikbuzz.user.Role;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "krikbuzz.ai.api-key=test-only-key", "krikbuzz.ai.model=gemini-test", "krikbuzz.ai.max-retries=0",
        "krikbuzz.ai.commentary-enabled=true", "krikbuzz.ai.moderation-enabled=true"})
@AutoConfigureMockMvc
class AiIntegrationTest {

    static final GeminiStub STUB;

    static {
        try {
            STUB = new GeminiStub();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void gemini(DynamicPropertyRegistry r) {
        r.add("krikbuzz.ai.base-url", STUB::baseUrl);
    }

    @AfterAll
    static void stop() {
        STUB.close();
    }

    @LocalServerPort int port;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestUsers testUsers;
    @Autowired SimulatorService simulator;
    @Autowired TeamRepository teams;
    @Autowired MatchEventStore store;
    @Autowired AIConversationRepository conversations;
    @Autowired AICommentaryRepository commentary;
    @Autowired ChatMessageRepository chat;

    long matchId;
    String homeName;

    @BeforeEach
    void setUp() {
        STUB.reset();
        STUB.fallback = req -> new GeminiStub.Reply(200, GeminiStub.text("Stub commentary.", "STOP"));
        var t = simulator.createDemoTeams();
        matchId = simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.CUSTOM, 2,
                null, null, null, 7L, 60000));
        homeName = teams.findById(t.homeTeamId()).orElseThrow().getName();
    }

    @Test
    void askIsGroundedInStoredMatchDataAndPersisted() throws Exception {
        simulator.start(matchId);
        simulator.step(matchId, 6);
        STUB.reset();
        STUB.fallback = req -> req.body().contains("\\nFAN QUESTION:\\n")
                ? new GeminiStub.Reply(200, GeminiStub.text("They are going at a steady rate.", "STOP"))
                : new GeminiStub.Reply(200, GeminiStub.text("Stub commentary.", "STOP"));
        String user = testUsers.bearer(Role.USER);

        String body = mvc.perform(post("/api/v1/matches/" + matchId + "/ask").header("Authorization", user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "How is the batting side doing?"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("They are going at a steady rate."))
                .andExpect(jsonPath("$.simulated").value(true))
                .andReturn().getResponse().getContentAsString();
        long ctxSeq = json.readTree(body).get("contextSequence").asLong();
        assertThat(ctxSeq).isEqualTo(store.lastSequence(matchId));

        // match on this test's question: background commentary for other matches shares the system prompt
        var call = STUB.requests.stream().filter(r -> r.body().contains("How is the batting side doing?"))
                .findFirst().orElseThrow();
        JsonNode sent = json.readTree(call.body());
        String prompt = sent.at("/contents/0/parts/0/text").asText();
        MatchScoreState s = store.currentState(matchId);
        var in = s.current();
        assertThat(prompt).contains("DATA SOURCE: SIMULATED", homeName,
                in.runs + "/" + in.wickets + " in " + in.oversText() + " overs", "RECENT DELIVERIES",
                "How is the batting side doing?");
        assertThat(sent.at("/systemInstruction/parts/0/text").asText()).contains("Use ONLY facts stated in MATCH CONTEXT");
        assertThat(call.apiKeyHeader()).isEqualTo("test-only-key");

        assertThat(conversations.findAll()).anySatisfy(c -> {
            assertThat(c.getQuestion()).isEqualTo("How is the batting side doing?");
            assertThat(c.getContextSequence()).isEqualTo(ctxSeq);
            assertThat(c.getModel()).isEqualTo("stub-model");
        });
    }

    @Test
    void askRequiresLoginValidatesAndMapsUpstreamErrors() throws Exception {
        mvc.perform(post("/api/v1/matches/" + matchId + "/ask").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"hi\"}")).andExpect(status().isUnauthorized());
        String user = testUsers.bearer(Role.USER);
        mvc.perform(post("/api/v1/matches/" + matchId + "/ask").header("Authorization", user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\" \"}")).andExpect(status().isBadRequest());

        STUB.enqueue(429, "{}");
        ask(user).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.aiError").value("RATE_LIMITED"));
        STUB.enqueue(200, "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}");
        ask(user).andExpect(status().isUnprocessableEntity());
        STUB.enqueue(500, "{}");
        ask(user).andExpect(status().isBadGateway());
        mvc.perform(post("/api/v1/matches/999999/ask").header("Authorization", user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"hi\"}")).andExpect(status().isNotFound());
    }

    @Test
    void perUserAskLimit() throws Exception {
        String user = testUsers.bearer(Role.USER);
        for (int i = 0; i < 10; i++) ask(user).andExpect(status().isOk());
        ask(user).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.aiError").value("USER_LIMIT"));
        ask(testUsers.bearer(Role.USER)).andExpect(status().isOk());
    }

    @Test
    void inningsSummaryGeneratedOnceAfterInningsCompletes() throws Exception {
        String user = testUsers.bearer(Role.USER);
        simulator.start(matchId);
        mvc.perform(get("/api/v1/matches/" + matchId + "/ai/summary/1").header("Authorization", user))
                .andExpect(status().isConflict());
        simulator.step(matchId, 2000);
        STUB.fallback = req -> new GeminiStub.Reply(200, GeminiStub.text(
                req.body().contains("Summarise innings") ? "Innings summary text." : "Stub commentary.", "STOP"));

        mvc.perform(get("/api/v1/matches/" + matchId + "/ai/summary/1")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/matches/" + matchId + "/ai/summary/1").header("Authorization", user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").value("Innings summary text."))
                .andExpect(jsonPath("$.type").value("INNINGS_SUMMARY"));
        long calls = STUB.requests.stream().filter(r -> r.body().contains("Summarise innings")).count();
        mvc.perform(get("/api/v1/matches/" + matchId + "/ai/summary/1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").value("Innings summary text."));
        assertThat(STUB.requests.stream().filter(r -> r.body().contains("Summarise innings")).count()).isEqualTo(calls);
    }

    @Test
    void insightsAreReusedUntilTheMatchMovesOn() throws Exception {
        String user = testUsers.bearer(Role.USER);
        simulator.start(matchId);
        simulator.step(matchId, 3);
        STUB.fallback = req -> new GeminiStub.Reply(200, GeminiStub.text(
                req.body().contains("insights") ? "- insight" : "Stub commentary.", "STOP"));
        long first = id(mvc.perform(post("/api/v1/matches/" + matchId + "/ai/insights").header("Authorization", user))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long again = id(mvc.perform(post("/api/v1/matches/" + matchId + "/ai/insights").header("Authorization", user))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(again).isEqualTo(first);
        simulator.step(matchId, 12);
        long fresh = id(mvc.perform(post("/api/v1/matches/" + matchId + "/ai/insights").header("Authorization", user))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(fresh).isNotEqualTo(first);
    }

    @Test
    void keyMomentsGetCommentaryBroadcastAfterCommit() throws Exception {
        String topic = "/topic/matches/" + matchId + "/ai";
        try (StompTestClient client = new StompTestClient(port, null, json)) {
            client.subscribe(topic);
            simulator.start(matchId);
            simulator.step(matchId, 12); // two full overs: at least one end-of-over moment
            JsonNode msg = client.next(topic);
            assertThat(msg.get("content").asText()).isEqualTo("Stub commentary.");
            assertThat(msg.get("eventSequence").asLong()).isPositive();
            assertThat(msg.get("type").asText()).isIn("BALL", "OVER");
        }
        mvc.perform(get("/api/v1/matches/" + matchId + "/ai/commentary"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].content").value("Stub commentary."));
    }

    @Test
    void aiModerationCanOnlyFlagAndFailsOpen() throws Exception {
        String user = testUsers.bearer(Role.USER);
        STUB.fallback = req -> req.body().contains("cricket fan chat")
                ? new GeminiStub.Reply(200, GeminiStub.text(
                        req.body().contains("you are useless") ? "{\"decision\":\"FLAG\",\"reason\":\"harassment\"}"
                                : "{\"decision\":\"ALLOW\",\"reason\":\"\"}", "STOP"))
                : new GeminiStub.Reply(200, GeminiStub.text("Stub commentary.", "STOP"));
        chatPost(user, "Great over from the spinner").andExpect(jsonPath("$.status").value("VISIBLE"));
        chatPost(user, "you are useless and everyone hates you").andExpect(jsonPath("$.status").value("FLAGGED"))
                .andExpect(jsonPath("$.moderationReason").value("AI review: harassment"));
        // rule-based rejection happens first; Gemini is not asked
        // count only moderation calls: background commentary from other tests may still reach the stub
        long before = moderationRequests();
        mvc.perform(post("/api/v1/matches/" + matchId + "/chat").header("Authorization", user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"see http://spam.example\"}"))
                .andExpect(status().isBadRequest());
        assertThat(moderationRequests()).isEqualTo(before);
        // upstream outage: message is still allowed
        STUB.fallback = req -> new GeminiStub.Reply(500, "{}");
        chatPost(testUsers.bearer(Role.USER), "Lovely shot").andExpect(jsonPath("$.status").value("VISIBLE"));
    }

    private static long moderationRequests() {
        return STUB.requests.stream().filter(r -> r.body().contains("cricket fan chat")).count();
    }

    @Test
    void statusReportsConfiguration() throws Exception {
        mvc.perform(get("/api/v1/ai/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.model").value("gemini-test"))
                .andExpect(jsonPath("$.commentaryEnabled").value(true));
    }

    private org.springframework.test.web.servlet.ResultActions ask(String user) throws Exception {
        return mvc.perform(post("/api/v1/matches/" + matchId + "/ask").header("Authorization", user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"Who is batting?\"}"));
    }

    private org.springframework.test.web.servlet.ResultActions chatPost(String user, String content) throws Exception {
        return mvc.perform(post("/api/v1/matches/" + matchId + "/chat").header("Authorization", user)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("content", content))))
                .andExpect(status().isCreated());
    }

    private long id(String body) throws Exception {
        return json.readTree(body).get("id").asLong();
    }
}
