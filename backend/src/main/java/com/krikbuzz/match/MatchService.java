package com.krikbuzz.match;

import com.krikbuzz.common.ConflictException;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.MatchDtos.MatchRequest;
import com.krikbuzz.match.MatchDtos.MatchResponse;
import com.krikbuzz.team.Team;
import com.krikbuzz.team.TeamService;
import com.krikbuzz.tournament.TournamentService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Service
@Transactional(readOnly = true)
public class MatchService {

    private final MatchRepository matches;
    private final TeamService teamService;
    private final TournamentService tournamentService;

    public MatchService(MatchRepository matches, TeamService teamService, TournamentService tournamentService) {
        this.matches = matches;
        this.teamService = teamService;
        this.tournamentService = tournamentService;
    }

    public Page<MatchResponse> list(Set<MatchStatus> statuses, MatchSource source, Pageable pageable) {
        Specification<Match> spec = (root, q, cb) -> cb.conjunction();
        if (statuses != null && !statuses.isEmpty()) {
            spec = spec.and((root, q, cb) -> root.get("status").in(statuses));
        }
        if (source != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("source"), source));
        }
        return matches.findAll(spec, pageable).map(MatchResponse::from);
    }

    public MatchResponse get(long id) {
        return MatchResponse.from(require(id));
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
