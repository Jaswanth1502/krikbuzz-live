package com.krikbuzz.team;

import com.krikbuzz.common.ConflictException;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.player.PlayerRepository;
import com.krikbuzz.team.TeamDtos.TeamRequest;
import com.krikbuzz.team.TeamDtos.TeamResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class TeamService {

    private final TeamRepository teams;
    private final PlayerRepository players;
    private final MatchRepository matches;

    public TeamService(TeamRepository teams, PlayerRepository players, MatchRepository matches) {
        this.teams = teams;
        this.players = players;
        this.matches = matches;
    }

    public Page<TeamResponse> search(String query, Pageable pageable) {
        Page<Team> page = (query == null || query.isBlank())
                ? teams.findAll(pageable)
                : teams.findByNameContainingIgnoreCaseOrShortNameIgnoreCase(query.trim(), query.trim(), pageable);
        return page.map(TeamResponse::from);
    }

    public TeamResponse get(long id) {
        return TeamResponse.from(require(id));
    }

    public Team require(long id) {
        return teams.findById(id).orElseThrow(() -> new ResourceNotFoundException("Team", id));
    }

    @Transactional
    public TeamResponse create(TeamRequest req) {
        Team t = new Team();
        apply(t, req);
        return TeamResponse.from(teams.save(t));
    }

    @Transactional
    public TeamResponse update(long id, TeamRequest req) {
        Team t = require(id);
        apply(t, req);
        return TeamResponse.from(t);
    }

    /** Deleting is refused while players or matches still reference the team, so no history is lost. */
    @Transactional
    public void delete(long id) {
        Team team = require(id);
        if (players.countByTeamId(id) > 0) {
            throw new ConflictException("Team still has players; move or delete them first");
        }
        if (matches.existsByHomeTeamIdOrAwayTeamId(id, id)) {
            throw new ConflictException("Team has matches and cannot be deleted");
        }
        teams.delete(team);
    }

    private static void apply(Team t, TeamRequest req) {
        t.setName(req.name().trim());
        t.setShortName(req.shortName().trim().toUpperCase(Locale.ROOT));
        t.setCountry(blankToNull(req.country()));
        t.setLogoUrl(blankToNull(req.logoUrl()));
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
