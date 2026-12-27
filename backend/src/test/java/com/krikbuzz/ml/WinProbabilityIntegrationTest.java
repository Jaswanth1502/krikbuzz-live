package com.krikbuzz.ml;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.integration.cricket.ProviderMatch;
import com.krikbuzz.integration.cricket.ProviderMatchImporter;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.prediction.WinPredictionRepository;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import com.krikbuzz.support.StompTestClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The ML service is replaced by a local stub that echoes a probability derived from the request. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class WinProbabilityIntegrationTest {

    static final HttpServer STUB;
    static final List<JsonNode> REQUESTS = new CopyOnWriteArrayList<>();
    static final ObjectMapper M = new ObjectMapper();
    /** Calls answered like a sleeping free host: a web page or 502 instead of a result. */
    static final AtomicInteger ASLEEP = new AtomicInteger();

    static {
        try {
            STUB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        STUB.createContext("/v1/win-probability", ex -> {
            JsonNode req = M.readTree(ex.getRequestBody());
            int asleep = ASLEEP.getAndUpdate(n -> Math.max(0, n - 1));
            if (asleep > 0) {
                byte[] page = "<html>waking up</html>".getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "text/html");
                ex.sendResponseHeaders(asleep % 2 == 0 ? 200 : 502, page.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(page);
                }
                return;
            }
            REQUESTS.add(req);
            // stub rule: batting side's chance = 0.30 + runs/1000, so it is easy to check the home/away flip
            double p = 0.30 + req.get("runs").asInt() / 1000.0;
            byte[] body = ("{\"battingTeamWinProbability\":" + p + ",\"modelVersion\":\"stub-v1\",\"evaluated\":true}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        });
        STUB.start();
    }

    @DynamicPropertySource
    static void ml(DynamicPropertyRegistry r) {
        r.add("krikbuzz.ml.base-url", () -> "http://127.0.0.1:" + STUB.getAddress().getPort());
        r.add("krikbuzz.ml.wake-retry-delay", () -> "20ms");
    }

    @AfterAll
    static void stop() {
        STUB.stop(0);
    }

    @LocalServerPort int port;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SimulatorService simulator;
    @Autowired WinPredictionRepository predictions;
    @Autowired ProviderMatchImporter importer;
    @Autowired MatchRepository matches;

    @Test
    void twentyOverDeliveriesGetStoredAndBroadcastWinProbability() throws Exception {
        var t = simulator.createDemoTeams();
        long id = simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.T20, null,
                null, null, null, 11L, 60000));
        String topic = "/topic/matches/" + id + "/win-probability";
        try (StompTestClient client = new StompTestClient(port, null, json)) {
            client.subscribe(topic);
            simulator.start(id);
            simulator.step(id, 14);
            JsonNode first = client.next(topic);
            assertThat(first.get("modelVersion").asText()).isEqualTo("stub-v1");
            assertThat(first.get("homeWinProbability").asDouble() + first.get("awayWinProbability").asDouble())
                    .isEqualTo(1.0);
        }
        awaitRowsStable(id, 8);
        var rows = predictions.findByMatchIdOrderByEventSequenceAsc(id);
        assertThat(rows).extracting(r -> r.getEventSequence()).isSorted().doesNotHaveDuplicates();

        mvc.perform(get("/api/v1/matches/" + id + "/win-probability")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.modelVersion").value("stub-v1"))
                .andExpect(jsonPath("$.series.length()").value(rows.size()));
        JsonNode req = REQUESTS.getLast();
        assertThat(req.get("innings").asInt()).isEqualTo(1);
        assertThat(req.has("target")).isFalse();
        assertThat(req.get("legalBalls").asInt()).isBetween(1, 120);
    }

    @Test
    void realMatchScoresAreStoredFromTheFirstBattingSidesView() throws Exception {
        String ext = "wp-" + System.nanoTime();
        var sl = new ProviderMatch.InningsScore("Beta Women " + ext + " Inning 1", 100, 4, "15.0");
        var slDone = new ProviderMatch.InningsScore("Beta Women " + ext + " Inning 1", 150, 6, "20");
        var ind = new ProviderMatch.InningsScore("Alpha Women " + ext + " Inning 1", 50, 1, "6");
        importScore(ext, "Live", sl);
        long id = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, ext).orElseThrow().getId();
        importScore(ext, "Live", ind, slDone);
        awaitRowsStable(id, 2);

        var rows = predictions.findByMatchIdOrderByEventSequenceAsc(id);
        // away side batting on 100: 0.30 + 0.100 for them, so 0.60 for the home side
        assertThat(rows.get(0).getHomeWinProb().doubleValue()).isEqualTo(0.6);
        assertThat(rows.get(1).getHomeWinProb().doubleValue()).isEqualTo(0.35);
        JsonNode chase = REQUESTS.stream().filter(r -> r.path("target").asInt() == 151).findFirst().orElseThrow();
        assertThat(chase.get("innings").asInt()).isEqualTo(2);
        assertThat(chase.get("legalBalls").asInt()).isEqualTo(36);
        assertThat(chase.get("gender").asText()).isEqualTo("female");

        // a shortened game is outside what the model knows
        importScore(ext, "Match reduced to 15 overs", new ProviderMatch.InningsScore(ind.inning(), 70, 2, "8"), slDone);
        Thread.sleep(500);
        assertThat(predictions.findByMatchIdOrderByEventSequenceAsc(id)).hasSize(2);
    }

    @Test
    void aSleepingMlServiceDoesNotLoseThePoint() throws Exception {
        String ext = "wake-" + System.nanoTime();
        ASLEEP.set(4);
        importScore(ext, "Live", new ProviderMatch.InningsScore("Beta Women " + ext + " Inning 1", 100, 4, "15.0"));
        long id = matches.findBySourceAndExternalId(MatchSource.CRICKETDATA, ext).orElseThrow().getId();
        awaitRowsStable(id, 1);
        assertThat(ASLEEP.get()).isZero();
    }

    private void importScore(String ext, String status, ProviderMatch.InningsScore... scores) {
        importer.importAll(List.of(new ProviderMatch("CRICKETDATA", ext, null, MatchFormat.T20, status, null, null,
                List.of("Alpha Women " + ext, "Beta Women " + ext), List.of(scores), true, false, null, null, null,
                null, null, List.of())));
    }

    @Test
    void otherFormatsAreNotScoredByTheT20Model() throws Exception {
        var t = simulator.createDemoTeams();
        long id = simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.CUSTOM, 5,
                null, null, null, 12L, 60000));
        simulator.start(id);
        simulator.step(id, 10);
        Thread.sleep(500);
        assertThat(predictions.findByMatchIdOrderByEventSequenceAsc(id)).isEmpty();
        mvc.perform(get("/api/v1/matches/" + id + "/win-probability")).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
        mvc.perform(get("/api/v1/matches/999999/win-probability")).andExpect(status().isNotFound());
    }

    /** Waits until at least {@code minRows} are saved AND the row count stops changing for 3 consecutive polls. */
    private void awaitRowsStable(long id, int minRows) throws InterruptedException {
        int lastSize = -1;
        int stablePolls = 0;
        for (int i = 0; i < 80; i++) {
            int size = predictions.findByMatchIdOrderByEventSequenceAsc(id).size();
            if (size >= minRows && size == lastSize) {
                stablePolls++;
                if (stablePolls >= 3) return;
            } else {
                stablePolls = 0;
            }
            lastSize = size;
            Thread.sleep(100);
        }
        assertThat(predictions.findByMatchIdOrderByEventSequenceAsc(id).size()).isGreaterThanOrEqualTo(minRows);
    }
}
