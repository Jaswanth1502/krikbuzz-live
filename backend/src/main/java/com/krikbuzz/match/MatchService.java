package com.krikbuzz.match;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.common.ConflictException;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.MatchDtos.MatchRequest;
import com.krikbuzz.match.MatchDtos.MatchResponse;
import com.krikbuzz.match.MatchDtos.ScoreSummary;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoreSnapshot;
import com.krikbuzz.team.Team;
import com.krikbuzz.team.TeamService;
import com.krikbuzz.tournament.TournamentService;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class MatchService {

    private final MatchRepository matches;
    private final MatchStateRepository states;
    private final ObjectMapper mapper;
    private final TeamService teamService;
    private final TournamentService tournamentService;

    public MatchService(MatchRepository matches, MatchStateRepository states, ObjectMapper mapper,
                        TeamService teamService, TournamentService tournamentService) {
        this.matches = matches;
        this.states = states;
        this.mapper = mapper;
        this.teamService = teamService;
        this.tournamentService = tournamentService;
    }

    public Page<MatchResponse> list(Set<MatchStatus> statuses, MatchSource source, Pageable pageable) {
        return list(statuses, source, null, null, pageable);
    }

    public Page<MatchResponse> list(Set<MatchStatus> statuses, MatchSource source,
                                    Set<MatchFormat> formats, String q, Pageable pageable) {
        Specification<Match> spec = (root, query, cb) -> cb.conjunction();
        if (statuses != null && !statuses.isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("status").in(statuses));
        }
        if (source != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("source"), source));
        }
        if (formats != null && !formats.isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("format").in(formats));
        }
        if (q != null && !q.isBlank()) {
            String pattern = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            spec = spec.and((root, query, cb) -> {
                var home = root.join("homeTeam", JoinType.LEFT);
                var away = root.join("awayTeam", JoinType.LEFT);
                var tr = root.join("tournament", JoinType.LEFT);
                return cb.or(
                        cb.like(cb.lower(home.get("name")), pattern),
                        cb.like(cb.lower(away.get("name")), pattern),
                        cb.like(cb.lower(root.get("venue")), pattern),
                        cb.like(cb.lower(tr.get("name")), pattern));
            });
        }
        Page<Match> page = matches.findAll(spec, pageable);
        Map<Long, MatchScoreState> stateMap = loadStates(page.getContent().stream().map(Match::getId).toList());
        return page.map(m -> toResponse(m, stateMap.get(m.getId())));
    }

    public MatchResponse get(long id) {
        Match m = require(id);
        MatchScoreState st = states.findById(m.getId()).map(this::parseState).orElse(null);
        return toResponse(m, st);
    }

    private Map<Long, MatchScoreState> loadStates(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return states.findAllById(ids).stream()
                .map(s -> Map.entry(s.getMatchId(), parseState(s)))
                .filter(e -> e.getValue() != null)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
    }

    private MatchScoreState parseState(MatchState row) {
        try {
            return mapper.readValue(row.getState(), MatchScoreState.class);
        } catch (Exception e) {
            return null;
        }
    }

    private static MatchResponse toResponse(Match m, MatchScoreState st) {
        if (st == null) return MatchResponse.from(m);
        if (st.innings != null && !st.innings.isEmpty()) {
            List<ScoreSummary> lines = st.innings.stream()
                    .map(MatchService::fromInnings)
                    .toList();
            String statusText = st.result != null ? st.result.text() : null;
            return MatchResponse.from(m, statusText, lines);
        }
        ScoreSnapshot snap = st.snapshot;
        if (snap != null) {
            List<ScoreSummary> lines = snap.lines() == null ? List.of() : snap.lines().stream()
                    .map(l -> new ScoreSummary(l.inning(), null, l.runs(), l.wickets(), l.overs()))
                    .toList();
            return MatchResponse.from(m, snap.statusText(), lines);
        }
        return MatchResponse.from(m);
    }

    private static ScoreSummary fromInnings(MatchScoreState.Innings inn) {
        int balls = inn.legalBalls;
        String overs = (balls / 6) + "." + (balls % 6);
        return new ScoreSummary("Innings " + inn.number, inn.battingTeamId, inn.runs, inn.wickets, overs);
    }

    public Match require(long id) {
        return matches.findWithTeamsById(id).orElseThrow(() -> new ResourceNotFoundException("Match", id));
    }

    /** Manually created matches are always SIMULATED; real matches only come from a provider adapter. */
    @Transactional
    public MatchResponse createSimulated(MatchRequest req) {
        Match m = new Match();
        m.setSource(MatchSource.SIMULATED);
        apply(m, req);
        return MatchResponse.from(matches.save(m));
    }

    @Transactional
    public MatchResponse update(long id, MatchRequest req) {
        Match m = require(id);
        requireEditable(m);
        apply(m, req);
        return MatchResponse.from(m);
    }

    @Transactional
    public void delete(long id) {
        Match m = require(id);
        requireEditable(m);
        matches.delete(m);
    }

    private static void requireEditable(Match m) {
        if (m.getSource() != MatchSource.SIMULATED) {
            throw new ConflictException("Matches imported from " + m.getSource() + " cannot be edited");
        }
        if (m.getStatus() != MatchStatus.SCHEDULED) {
            throw new ConflictException("Only SCHEDULED matches can be changed; this match is " + m.getStatus());
        }
    }

    private void apply(Match m, MatchRequest req) {
        if (req.homeTeamId().equals(req.awayTeamId())) {
            throw new InvalidMatchException("A team cannot play itself");
        }
        Team home = teamService.require(req.homeTeamId());
        Team away = teamService.require(req.awayTeamId());
        m.setHomeTeam(home);
        m.setAwayTeam(away);
        m.setFormat(req.format());
        m.setOversPerInnings(MatchRules.resolveOvers(req.format(), req.oversPerInnings()));
        m.setVenue(req.venue() == null || req.venue().isBlank() ? null : req.venue().trim());
        m.setScheduledStart(req.scheduledStart());
        m.setTournament(req.tournamentId() == null ? null : tournamentService.require(req.tournamentId()));
    }
}
