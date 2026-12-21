package com.krikbuzz.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import com.krikbuzz.support.StompTestClient;
import com.krikbuzz.support.TestUsers;
import com.krikbuzz.user.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;
import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "krikbuzz.chat.blocked-words=badword,worseword")
@AutoConfigureMockMvc
class ChatIntegrationTest {

    @LocalServerPort int port;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestUsers testUsers;
    @Autowired SimulatorService simulator;

    long matchId;
    String topic;

    @BeforeEach
    void match() {
        var t = simulator.createDemoTeams();
        matchId = simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.CUSTOM, 5,
                null, null, null, 1L, 60000));
        topic = "/topic/matches/" + matchId + "/chat";
    }

    @Test
    void restPostIsPersistedBroadcastAndListed() throws Exception {
        String user = testUsers.bearer(Role.USER);
        try (StompTestClient listener = new StompTestClient(port, null, json)) {
            listener.subscribe(topic);
            send(user, "What a cover drive!").andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("VISIBLE"));
            JsonNode ev = listener.next(topic);
            assertThat(ev.get("kind").asText()).isEqualTo("MESSAGE");
            assertThat(ev.get("message").get("content").asText()).isEqualTo("What a cover drive!");
            assertThat(ev.get("message").get("id").asLong()).isPositive(); // persisted before broadcast
        }
        send(user, "Second").andExpect(status().isCreated());
        mvc.perform(get("/api/v1/matches/" + matchId + "/chat"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value("Second"))
                .andExpect(jsonPath("$[1].content").value("What a cover drive!"));
        send(null, "hello").andExpect(status().isUnauthorized());
    }

    @Test
    void moderationRules() throws Exception {
        String user = testUsers.bearer(Role.USER);
        send(user, "visit http://spam.example now").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Links are not allowed in match chat"));
        send(user, "goooooooooooooal").andExpect(status().isBadRequest());
        send(user, "THIS IS ALL SHOUTING TEXT").andExpect(status().isBadRequest());
        send(user, "   ").andExpect(status().isBadRequest());
        send(user, "x".repeat(501)).andExpect(status().isBadRequest());
    }

    @Test
    void rateLimitAfterFiveMessages() throws Exception {
        String user = testUsers.bearer(Role.USER);
        for (int i = 0; i < 5; i++) send(user, "msg " + i).andExpect(status().isCreated());
        send(user, "one too many").andExpect(status().isTooManyRequests());
        send(testUsers.bearer(Role.USER), "other user is fine").andExpect(status().isCreated());
    }

    @Test
    void flaggedMessagesAreHiddenUntilApprovedAndHidingRemovesThem() throws Exception {
        String user = testUsers.bearer(Role.USER);
        String admin = testUsers.bearer(Role.ADMIN);
        try (StompTestClient listener = new StompTestClient(port, null, json)) {
            listener.subscribe(topic);
            long flaggedId = id(send(user, "that was a BadWord moment").andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("FLAGGED")));
            assertThat(listener.poll(topic, 600)).isNull();
            mvc.perform(get("/api/v1/matches/" + matchId + "/chat")).andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get("/api/v1/admin/chat/flagged").header("Authorization", admin))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.id == " + flaggedId + ")]").exists());

            mvc.perform(post("/api/v1/admin/chat/messages/" + flaggedId + "/approve").header("Authorization", admin))
                    .andExpect(status().isOk());
            assertThat(listener.next(topic).get("kind").asText()).isEqualTo("MESSAGE");

            mvc.perform(post("/api/v1/admin/chat/messages/" + flaggedId + "/hide").header("Authorization", admin))
                    .andExpect(status().isOk());
            JsonNode removed = listener.next(topic);
            assertThat(removed.get("kind").asText()).isEqualTo("REMOVED");
            assertThat(removed.get("removedId").asLong()).isEqualTo(flaggedId);
            mvc.perform(post("/api/v1/admin/chat/messages/" + flaggedId + "/hide").header("Authorization", user))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void stompSendNeedsValidToken() throws Exception {
        try (StompTestClient fan = new StompTestClient(port, testUsers.bearer(Role.USER), json);
             StompTestClient anon = new StompTestClient(port, null, json)) {
            fan.subscribe(topic);
            anon.subscribe("/user/queue/errors");
            fan.send("/app/matches/" + matchId + "/chat", Map.of("content", "Sent over STOMP"));
            assertThat(fan.next(topic).get("message").get("content").asText()).isEqualTo("Sent over STOMP");

            anon.send("/app/matches/" + matchId + "/chat", Map.of("content", "anonymous"));
            assertThat(anon.next("/user/queue/errors").get("error").asText()).isEqualTo("Log in to chat");
            assertThat(fan.poll(topic, 500)).isNull();
        }
        assertThatThrownBy(() -> new StompTestClient(port, "Bearer not-a-jwt", json))
                .isInstanceOf(ExecutionException.class);
    }

    private ResultActions send(String bearer, String content) throws Exception {
        var req = post("/api/v1/matches/" + matchId + "/chat").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("content", content)));
        if (bearer != null) req.header("Authorization", bearer);
        return mvc.perform(req);
    }

    private long id(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
}
