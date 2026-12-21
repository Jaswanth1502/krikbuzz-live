package com.krikbuzz.match;

import com.krikbuzz.delivery.Delivery;
import com.krikbuzz.delivery.DeliveryRepository;
import com.krikbuzz.innings.Innings;
import com.krikbuzz.innings.InningsRepository;
import com.krikbuzz.innings.InningsStatus;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoringEvent;
import com.krikbuzz.scoring.ScoringException;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Event log → projections, dedupe and rollback on invalid events. */
@SpringBootTest
class EventPipelineIntegrationTest {

    @Autowired SimulatorService simulator;
    @Autowired MatchEventStore store;
    @Autowired MatchEventRepository events;
    @Autowired MatchService matchService;
    @Autowired InningsRepository innings;
    @Autowired DeliveryRepository deliveries;
    @Autowired TransactionTemplate tx;

    @Test
    void projectionsMatchTheEventLogForAFullMatch() {
        long id = newSim(11L);
        simulator.start(id);
        simulator.step(id, 2000);
        MatchScoreState s = store.currentState(id);

        List<Innings> rows = innings.findByMatchIdOrderByInningsNumberAsc(id);
        assertThat(rows).hasSize(2);
        long deliveryEvents = events.findByMatchIdAndSequenceGreaterThanOrderBySequenceAsc(id, 0).stream()
                .filter(e -> e.getEventType() == MatchEventType.DELIVERY).count();
        assertThat(deliveries.countByInningsMatchId(id)).isEqualTo(deliveryEvents);

        for (Innings row : rows) {
            MatchScoreState.Innings in = s.innings.get(row.getInningsNumber() - 1);
            assertThat(row.getStatus()).isEqualTo(InningsStatus.COMPLETED);
            assertThat(row.getRuns()).isEqualTo(in.runs);
            assertThat((int) row.getWickets()).isEqualTo(in.wickets);
            assertThat(row.getLegalBalls()).isEqualTo(in.legalBalls);
            assertThat(row.getExtras()).isEqualTo(in.extras.total());
            List<Delivery> balls = deliveries.findByInningsIdOrderByIdAsc(row.getId());
            assertThat(balls.stream().mapToInt(d -> d.getRunsBatter() + d.getExtrasRuns()).sum()).isEqualTo(in.runs);
            assertThat(balls.stream().filter(Delivery::isLegal).count()).isEqualTo(in.legalBalls);
            assertThat(balls.stream().filter(Delivery::isWicket).count()).isEqualTo(in.wickets);
            assertThat(balls).allSatisfy(d -> assertThat(d.getOverNumber()).isBetween(0, 4));
            // ball numbers within an over are consecutive from 1
            assertThat(balls.get(0).getBallInOver()).isEqualTo((short) 1);
        }
        assertThat(rows.get(1).getTarget()).isEqualTo(rows.get(0).getRuns() + 1);
    }

    @Test
    void duplicateExternalEventIsIgnored() {
        long id = newSim(12L);
        simulator.start(id);
        Match m = matchService.require(id);
        var cfg = simulator.config(id);
        ScoringEvent start = new ScoringEvent.MatchStarted(m.getHomeTeam().getId(),
                com.krikbuzz.match.TossDecision.BAT, m.getHomeTeam().getId(), cfg.getHomeXi(),
                m.getAwayTeam().getId(), cfg.getAwayXi());
        var first = tx.execute(t -> store.appendScoring(m, MatchSource.SIMULATED, start, "ext-1"));
        var second = tx.execute(t -> store.appendScoring(m, MatchSource.SIMULATED, start, "ext-1"));
        assertThat(first.duplicate()).isFalse();
        assertThat(second.duplicate()).isTrue();
        assertThat(second.sequence()).isEqualTo(first.sequence());
        assertThat(store.lastSequence(id)).isEqualTo(1);
    }

    @Test
    void invalidEventRollsBackEverything() {
        long id = newSim(13L);
        simulator.start(id);
        simulator.step(id, 3); // toss, innings start, first ball
        long before = store.lastSequence(id);
        long ballsBefore = deliveries.countByInningsMatchId(id);
        Match m = matchService.require(id);
        // wrong striker
        ScoringEvent bad = new ScoringEvent.Delivery(1, 2, 3, 0, null, 0, null, null);
        assertThatThrownBy(() -> tx.execute(t -> store.appendScoring(m, MatchSource.SIMULATED, bad, null)))
                .isInstanceOf(ScoringException.class);
        assertThat(store.lastSequence(id)).isEqualTo(before);
        assertThat(deliveries.countByInningsMatchId(id)).isEqualTo(ballsBefore);
        assertThat(events.findMaxSequence(id)).isEqualTo(before);
    }

    private long newSim(long seed) {
        var t = simulator.createDemoTeams();
        return simulator.create(new CreateSimulationRequest(t.homeTeamId(), t.awayTeamId(), MatchFormat.CUSTOM, 5,
                null, null, null, seed, 3000));
    }
}
