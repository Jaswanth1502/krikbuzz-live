package com.krikbuzz.player;

import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.player.PlayerDtos.PlayerRequest;
import com.krikbuzz.player.PlayerDtos.PlayerResponse;
import com.krikbuzz.team.TeamRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class PlayerService {

    private final PlayerRepository players;
    private final TeamRepository teams;

    public PlayerService(PlayerRepository players, TeamRepository teams) {
        this.players = players;
        this.teams = teams;
    }

    public Page<PlayerResponse> search(String query, Pageable pageable) {
        Page<Player> page = (query == null || query.isBlank())
                ? players.findAllBy(pageable)
                : players.findByFullNameContainingIgnoreCase(query.trim(), pageable);
        return page.map(PlayerResponse::from);
    }

    public List<PlayerResponse> byTeam(long teamId) {
        return players.findByTeamIdOrderByFullNameAsc(teamId).stream().map(PlayerResponse::from).toList();
    }

    public PlayerResponse get(long id) {
        return PlayerResponse.from(require(id));
    }

    public Player require(long id) {
        return players.findById(id).orElseThrow(() -> new ResourceNotFoundException("Player", id));
    }

    @Transactional
    public PlayerResponse create(PlayerRequest req) {
        Player p = new Player();
        apply(p, req);
        return PlayerResponse.from(players.save(p));
    }

    @Transactional
    public PlayerResponse update(long id, PlayerRequest req) {
        Player p = require(id);
        apply(p, req);
        return PlayerResponse.from(p);
    }

    @Transactional
    public void delete(long id) {
        players.delete(require(id));
        players.flush();
    }

    private void apply(Player p, PlayerRequest req) {
        p.setFullName(req.fullName().trim());
        p.setTeam(req.teamId() == null ? null
                : teams.findById(req.teamId()).orElseThrow(() -> new ResourceNotFoundException("Team", req.teamId())));
        p.setRole(req.role());
        p.setBattingStyle(req.battingStyle());
        p.setBowlingStyle(req.bowlingStyle());
        p.setCountry(req.country());
        p.setDateOfBirth(req.dateOfBirth());
    }
}
