package com.krikbuzz.simulator;

import com.krikbuzz.common.ConflictException;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.InvalidMatchException;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchDtos.MatchRequest;
import com.krikbuzz.match.MatchEventStore;
import com.krikbuzz.match.MatchEventType;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchLifecycle;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchService;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.match.TossDecision;
import com.krikbuzz.player.Player;
import com.krikbuzz.player.PlayerRepository;
import com.krikbuzz.player.PlayerRole;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoringEvent;
import com.krikbuzz.simulator.SimulatorDtos.CreateSimulationRequest;
import com.krikbuzz.simulator.SimulatorDtos.DemoTeamsResponse;
import com.krikbuzz.simulator.SimulatorDtos.StepResult;
import com.krikbuzz.team.Team;
import com.krikbuzz.team.TeamRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lifecycle of simulated matches. Each step is one transaction: generate → validate/apply → persist. */
@Service
public class SimulatorService {

    static final int DEFAULT_INTERVAL_MS = 3000;
    private static final SecureRandom SEEDS = new SecureRandom();

    private final MatchService matchService;
    private final MatchRepository matches;
    private final PlayerRepository players;
    private final TeamRepository teams;
    private final SimulatorConfigRepository configs;
    private final MatchEventStore store;
    private final ApplicationEventPublisher publisher;

    public SimulatorService(MatchService matchService, MatchRepository matches, PlayerRepository players,
                            TeamRepository teams, SimulatorConfigRepository configs, MatchEventStore store,
                            ApplicationEventPublisher publisher) {
        this.matchService = matchService;
        this.matches = matches;
        this.players = players;
        this.teams = teams;
        this.configs = configs;
        this.store = store;
        this.publisher = publisher;
    }

    @Transactional
    public long create(CreateSimulationRequest req) {
        if (req.format() == MatchFormat.TEST) {
            throw new InvalidMatchException("The simulator supports limited-overs formats only (T20, ODI, CUSTOM)");
        }
        List<Long> homeXi = resolveXi(req.homeTeamId(), req.homeXi());
        List<Long> awayXi = resolveXi(req.awayTeamId(), req.awayXi());
        long matchId = matchService.createSimulated(new MatchRequest(req.homeTeamId(), req.awayTeamId(), req.format(),
                req.oversPerInnings(), req.venue(), null, null)).id();
        long seed = req.seed() != null ? req.seed() : SEEDS.nextLong();
        int interval = req.ballIntervalMs() != null ? req.ballIntervalMs() : DEFAULT_INTERVAL_MS;
        configs.save(new SimulatorConfig(matchId, homeXi, awayXi, seed, interval));
        store.initialize(matchService.require(matchId));
        return matchId;
    }

    private List<Long> resolveXi(long teamId, List<Long> requested) {
        if (requested == null) {
            List<Long> squad = players.findByTeamIdOrderByFullNameAsc(teamId).stream().map(Player::getId).toList();
            if (squad.size() < 11) {
                throw new InvalidMatchException("Team " + teamId + " has " + squad.size()
                        + " players; the simulator needs at least 11");
            }
            return squad.subList(0, 11);
        }
        if (new HashSet<>(requested).size() != 11) throw new InvalidMatchException("Playing XI must be 11 distinct players");
        for (Long id : requested) {
            Player p = players.findById(id).orElseThrow(() -> new ResourceNotFoundException("Player", id));
            if (p.getTeam() == null || !p.getTeam().getId().equals(teamId)) {
                throw new InvalidMatchException("Player " + id + " is not in team " + teamId);
            }
        }
        return List.copyOf(requested);
    }

    @Transactional
    public void start(long matchId) {
        Match m = requireSimulated(matchId);
        if (m.getStatus() != MatchStatus.SCHEDULED) throw new ConflictException("Match is already " + m.getStatus());
        m.setStatus(MatchStatus.LIVE);
        matches.flush(); // optimistic version check: two concurrent starts cannot both succeed
        publisher.publishEvent(new MatchLifecycle.WentLive(matchId));
    }

    @Transactional
    public void pause(long matchId) {
        Match m = requireSimulated(matchId);
        if (m.getStatus() != MatchStatus.LIVE) throw new ConflictException("Only a LIVE match can be paused");
        m.setStatus(MatchStatus.PAUSED);
        store.appendControl(m, MatchSource.SIMULATED, MatchEventType.MATCH_PAUSED, Map.of());
        matches.flush();
    }

    @Transactional
    public void resume(long matchId) {
        Match m = requireSimulated(matchId);
        if (m.getStatus() != MatchStatus.PAUSED) throw new ConflictException("Only a PAUSED match can be resumed");
        m.setStatus(MatchStatus.LIVE);
        store.appendControl(m, MatchSource.SIMULATED, MatchEventType.MATCH_RESUMED, Map.of());
        matches.flush();
    }

    /**
     * Generates and applies up to {@code count} events. Allowed while LIVE (runner) or PAUSED (manual stepping).
     */
    @Transactional
    public StepResult step(long matchId, int count) {
        Match m = requireSimulated(matchId);
        if (m.getStatus() != MatchStatus.LIVE && m.getStatus() != MatchStatus.PAUSED) {
            throw new ConflictException("Match is " + m.getStatus() + "; start it first");
        }
        SimulatorConfig cfg = configs.findById(matchId).orElseThrow(() -> new ResourceNotFoundException("Simulation", matchId));
        MatchScoreState state = store.lockState(matchId);
        long seq = store.lastSequence(matchId);
        int applied = 0;
        while (applied < count && state.phase != MatchScoreState.Phase.COMPLETED) {
            ScoringEvent next = DeliveryGenerator.next(state, m.getHomeTeam().getId(), cfg.getHomeXi(),
                    m.getAwayTeam().getId(), cfg.getAwayXi(), cfg.getSeed(), seq + 1);
            MatchEventStore.Appended a = store.appendScoring(m, MatchSource.SIMULATED, next, null);
            state = a.state();
            seq = a.sequence();
            applied++;
        }
        if (state.phase == MatchScoreState.Phase.COMPLETED && m.getStatus() != MatchStatus.COMPLETED) {
            complete(m, state);
            seq = store.appendControl(m, MatchSource.SIMULATED, MatchEventType.MATCH_COMPLETED,
                    resultPayload(m, state));
            publisher.publishEvent(new MatchLifecycle.Completed(matchId));
        }
        return new StepResult(matchId, applied, seq, state.phase.name(), state.phase == MatchScoreState.Phase.COMPLETED);
    }

    private void complete(Match m, MatchScoreState s) {
        m.setStatus(MatchStatus.COMPLETED);
        if (s.tossWinnerTeamId != null) {
            m.setTossWinner(s.tossWinnerTeamId.equals(m.getHomeTeam().getId()) ? m.getHomeTeam() : m.getAwayTeam());
            m.setTossDecision(TossDecision.valueOf(s.tossDecision));
        }
        if (s.result.winnerTeamId() != null) {
            Team w = s.result.winnerTeamId().equals(m.getHomeTeam().getId()) ? m.getHomeTeam() : m.getAwayTeam();
            m.setWinner(w);
            m.setResultText(w.getName() + " " + s.result.text());
        } else {
            m.setResultText(s.result.text());
        }
    }

    private static Map<String, Object> resultPayload(Match m, MatchScoreState s) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("resultType", s.result.type().name());
        p.put("winnerTeamId", s.result.winnerTeamId());
        p.put("margin", s.result.margin());
        p.put("text", m.getResultText());
        return p;
    }

    @Transactional(readOnly = true)
    public Match requireSimulated(long matchId) {
        Match m = matchService.require(matchId);
        if (m.getSource() != MatchSource.SIMULATED) {
            throw new ConflictException("Match " + matchId + " is not a simulated match");
        }
        return m;
    }

    @Transactional(readOnly = true)
    public SimulatorConfig config(long matchId) {
        return configs.findById(matchId).orElseThrow(() -> new ResourceNotFoundException("Simulation", matchId));
    }

    /** Two clearly labelled demo teams with 11 players each, for trying the simulator. */
    @Transactional
    public DemoTeamsResponse createDemoTeams() {
        String suffix = Integer.toString(SEEDS.nextInt(9000) + 1000);
        Team home = demoTeam("Demo Emeralds " + suffix, "DE" + suffix);
        Team away = demoTeam("Demo Chargers " + suffix, "DC" + suffix);
        return new DemoTeamsResponse(home.getId(), away.getId());
    }

    private Team demoTeam(String name, String shortName) {
        Team t = new Team();
        t.setName(name);
        t.setShortName(shortName);
        t.setCountry("Demo");
        t = teams.save(t);
        PlayerRole[] roles = {PlayerRole.BATTER, PlayerRole.BATTER, PlayerRole.BATTER, PlayerRole.BATTER,
                PlayerRole.WICKET_KEEPER, PlayerRole.ALL_ROUNDER, PlayerRole.ALL_ROUNDER, PlayerRole.BOWLER,
                PlayerRole.BOWLER, PlayerRole.BOWLER, PlayerRole.BOWLER};
        for (int i = 0; i < 11; i++) {
            Player p = new Player();
            // "01 …" prefixes keep the default name-ordered XI in batting order
            p.setFullName(String.format("%02d %s Player %d", i + 1, shortName, i + 1));
            p.setTeam(t);
            p.setRole(roles[i]);
            p.setCountry("Demo");
            players.save(p);
        }
        return t;
    }
}
