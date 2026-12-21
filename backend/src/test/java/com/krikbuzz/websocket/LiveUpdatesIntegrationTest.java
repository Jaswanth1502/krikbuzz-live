package com.krikbuzz.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEventRepository;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchEventType;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.scoring.ScoringEvent;
import com.krikbuzz.scoring.ScoringException;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** Real WebSocket/STOMP round trips against an embedded server on a random port. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class LiveUpdatesIntegrationTest {

    @LocalServerPort int port;
    @Autowired SimulatorService simulator;
    @Autowired MatchEventStore store;
    @Autowired MatchEventRepository events;
    @Autowired MatchService matchService;
    @Autowired TransactionTemplate tx;
    @Autowired ObjectMapper mapper;
    @Autowired MockMvc mvc;

    @Test
    void broadcastsCommittedEventsInSequenceWithScore() throws Exception {
        long id = newSim(21L);
        simulator.start(id);
        try (LiveClient client = new LiveClient(port, id, mapper)) {
            simulator.step(id, 8);
            List<LiveMessage> got = new ArrayList<>();
            for (int i = 0; i < 8; i++) got.add(client.next());

            assertThat(got).extracting(LiveMessage::sequence).containsExactly(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L);
            assertThat(got.get(0).type()).isEqualTo(MatchEventType.MATCH_STARTED);
            assertThat(got.get(1).type()).isEqualTo(MatchEventType.INNINGS_STARTED);
            LiveMessage last = got.get(7);
            assertThat(last.score().innings()).isEqualTo(1);
            assertThat(last.score().runs()).isEqualTo(store.currentState(id).current().runs);
            // persist before broadcast: every received sequence is already in the database
            for (LiveMessage m : got) {
                assertThat(events.findByMatchIdAndSequenceGreaterThanOrderBySequenceAsc(id, m.sequence() - 1))
                        .isNotEmpty();
            }
        }
    }

    @Test
    void rolledBackEventsAreNeverBroadcast() throws Exception {
        long id = newSim(22L);
        simulator.start(id);
        simulator.step(id, 3);
        try (LiveClient client = new LiveClient(port, id, mapper)) {
            Match m = matchService.require(id);
            ScoringEvent bad = new ScoringEvent.Delivery(1, 2, 3, 0, null, 0, null, null);
            assertThatThrownBy(() -> tx.execute(t -> store.appendScoring(m, MatchSource.SIMULATED, bad, null)))
                    .isInstanceOf(ScoringException.class);
            assertThat(client.received.poll(700, TimeUnit.MILLISECONDS)).isNull();
            simulator.step(id, 1);
            assertThat(client.next().sequence()).isEqualTo(4L);
        }
    }

    @Test
    void reconnectingClientCatchesUpThroughReplay() throws Exception {
        long id = newSim(23L);
        simulator.start(id);
        long lastSeen;
        try (LiveClient first = new LiveClient(port, id, mapper)) {
            simulator.step(id, 5);
            for (int i = 0; i < 5; i++) first.next();
            lastSeen = 5;
        }
        simulator.step(id, 4); // happens while disconnected: sequences 6..9

        try (LiveClient again = new LiveClient(port, id, mapper)) {
            String body = mvc.perform(get("/api/v1/matches/" + id + "/events?afterSeq=" + lastSeen))
                    .andReturn().getResponse().getContentAsString();
            JsonNode missed = mapper.readTree(body);
            assertThat(missed).hasSize(4);
            assertThat(missed.get(0).get("sequence").asLong()).isEqualTo(6);
            assertThat(missed.get(3).get("sequence").asLong()).isEqualTo(9);
            simulator.step(id, 1);
            assertThat(again.next().sequence()).isEqualTo(10L); // live stream continues with no gap
        }
    }

    private long newSim(long seed) {
        var t = simulator.createDemoTeams();
        return simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.CUSTOM, 5,
                null, null, null, seed, 60000));
    }
}
