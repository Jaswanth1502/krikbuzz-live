package com.krikbuzz.persistence;

import com.krikbuzz.innings.Innings;
import com.krikbuzz.innings.InningsRepository;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchEvent;
import com.krikbuzz.match.MatchEventRepository;
import com.krikbuzz.match.MatchEventType;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchState;
import com.krikbuzz.match.MatchStateRepository;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.team.Team;
import com.krikbuzz.team.TeamRepository;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs against real PostgreSQL with the Flyway schema. Hibernate's ddl-auto=validate means context
 * startup itself proves that every entity matches the migration. Each test rolls back.
 */
@SpringBootTest
@Transactional
class SchemaIntegrationTest {

    @Autowired Flyway flyway;
    @Autowired EntityManager em;
    @Autowired TeamRepository teams;
    @Autowired MatchRepository matches;
    @Autowired MatchEventRepository events;
    @Autowired MatchStateRepository states;
    @Autowired InningsRepository innings;
    @Autowired UserRepository users;

    @Test
    void flywayAppliedAllMigrations() {
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("7");
    }

    @Test
    void persistsMatchWithDefaultsAndTimestamps() {
        Match m = matches.saveAndFlush(newMatch());
        assertThat(m.getId()).isNotNull();
        assertThat(m.getStatus()).isEqualTo(MatchStatus.SCHEDULED);
        assertThat(m.getCreatedAt()).isNotNull();
        assertThat(m.getUpdatedAt()).isNotNull();
    }

    @Test
    void rejectsMatchAgainstItself() {
        Team t = team("SAME");
        Match m = new Match();
        m.setSource(MatchSource.SIMULATED);
        m.setFormat(MatchFormat.T20);
        m.setHomeTeam(t);
        m.setAwayTeam(t);
        assertThatThrownBy(() -> matches.saveAndFlush(m)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void realMatchRequiresExternalId() {
        Match m = newMatch();
        m.setSource(MatchSource.CRICKETDATA);
        assertThatThrownBy(() -> matches.saveAndFlush(m)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void replaysEventsInSequenceOrderAndJsonRoundTrips() {
        Match m = matches.saveAndFlush(newMatch());
        events.saveAndFlush(event(m, 2, "{\"runs\": 4}"));
        events.saveAndFlush(event(m, 1, "{\"runs\": 1}"));
        events.saveAndFlush(event(m, 3, "{\"runs\": 6}"));
        em.clear();

        List<MatchEvent> replay = events.findByMatchIdAndSequenceGreaterThanOrderBySequenceAsc(m.getId(), 1);
        assertThat(replay).extracting(MatchEvent::getSequence).containsExactly(2L, 3L);
        assertThat(replay.get(0).getPayload()).contains("\"runs\"").contains("4");
        assertThat(events.findMaxSequence(m.getId())).isEqualTo(3L);
    }

    @Test
    void rejectsDuplicateSequence() {
        Match m = matches.saveAndFlush(newMatch());
        events.saveAndFlush(event(m, 1, "{}"));
        assertThatThrownBy(() -> events.saveAndFlush(event(m, 1, "{}")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsDuplicateExternalEvent() {
        Match m = matches.saveAndFlush(newMatch());
        MatchEvent a = event(m, 1, "{}");
        a.setExternalEventId("ext-1");
        events.saveAndFlush(a);
        assertThat(events.existsByMatchIdAndSourceAndExternalEventId(m.getId(), MatchSource.SIMULATED, "ext-1")).isTrue();
        MatchEvent b = event(m, 2, "{}");
        b.setExternalEventId("ext-1");
        assertThatThrownBy(() -> events.saveAndFlush(b)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void matchStateSharesMatchPrimaryKey() {
        Match m = matches.saveAndFlush(newMatch());
        MatchState s = states.saveAndFlush(new MatchState(m, "{\"innings\": 1}"));
        assertThat(s.getMatchId()).isEqualTo(m.getId());
    }

    @Test
    void rejectsDuplicateInningsNumber() {
        Match m = matches.saveAndFlush(newMatch());
        innings.saveAndFlush(newInnings(m, 1));
        assertThatThrownBy(() -> innings.saveAndFlush(newInnings(m, 1)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void emailUniquenessIsCaseInsensitive() {
        users.saveAndFlush(user("Fan@Example.com", "fan1"));
        assertThat(users.findByEmailIgnoreCase("fan@example.com")).isPresent();
        assertThatThrownBy(() -> users.saveAndFlush(user("fan@example.com", "fan2")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ---------------------------------------------------------------- helpers

    private Team team(String code) {
        Team t = new Team();
        t.setName("Team " + code);
        t.setShortName(code);
        return teams.saveAndFlush(t);
    }

    private Match newMatch() {
        Match m = new Match();
        m.setSource(MatchSource.SIMULATED);
        m.setFormat(MatchFormat.T20);
        m.setOversPerInnings(20);
        m.setHomeTeam(team("HOM"));
        m.setAwayTeam(team("AWY"));
        return m;
    }

    private Innings newInnings(Match m, int number) {
        Innings i = new Innings();
        i.setMatch(m);
        i.setInningsNumber((short) number);
        i.setBattingTeam(m.getHomeTeam());
        i.setBowlingTeam(m.getAwayTeam());
        return i;
    }

    private static MatchEvent event(Match m, long seq, String payload) {
        MatchEvent e = new MatchEvent();
        e.setMatch(m);
        e.setSequence(seq);
        e.setEventType(MatchEventType.DELIVERY);
        e.setSource(MatchSource.SIMULATED);
        e.setPayload(payload);
        e.setOccurredAt(Instant.now());
        return e;
    }

    private static User user(String email, String username) {
        User u = new User();
        u.setEmail(email);
        u.setUsername(username);
        u.setPasswordHash("not-a-real-hash");
        return u;
    }
}
