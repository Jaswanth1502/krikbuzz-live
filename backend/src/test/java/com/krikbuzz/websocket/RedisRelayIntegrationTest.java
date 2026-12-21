package com.krikbuzz.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

/** Same flow with the Redis Pub/Sub relay enabled (needs Redis on REDIS_HOST:REDIS_PORT, as in CI). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "krikbuzz.realtime.redis-relay=true")
class RedisRelayIntegrationTest {

    @LocalServerPort int port;
    @Autowired SimulatorService simulator;
    @Autowired ObjectMapper mapper;
    @Autowired LiveRelay relay;

    @Test
    void eventsTravelThroughRedis() throws Exception {
        assertThat(relay).isInstanceOf(RedisLiveRelay.class);
        var t = simulator.createDemoTeams();
        long id = simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.CUSTOM, 5,
                null, null, null, 31L, 60000));
        simulator.start(id);
        try (LiveClient client = new LiveClient(port, id, mapper)) {
            simulator.step(id, 3);
            assertThat(client.next().sequence()).isEqualTo(1L);
            assertThat(client.next().sequence()).isEqualTo(2L);
            assertThat(client.next().sequence()).isEqualTo(3L);
        }
    }
}
