package com.krikbuzz.player;

import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.player.PlayerDtos.PlayerRequest;
import com.krikbuzz.player.PlayerDtos.PlayerResponse;
import com.krikbuzz.team.TeamRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class PlayerService {

    private final PlayerRepository players;
    private final TeamRepository teams;

    public PlayerService(PlayerRepository players, TeamRepository teams) {
        this.players = players;
        this.teams = teams;
    }

    /** Most experienced first, so a surname search starts with the player people usually mean. */
    private static final Sort BY_EXPERIENCE = Sort.by(Sort.Order.desc("careerMatches"), Sort.Order.asc("fullName"),
            Sort.Order.asc("id"));

    /** Every typed word must appear in one of the player's known names, in any order: "kohli virat" finds Virat Kohli. */
    public Page<PlayerResponse> search(String query, Pageable pageable) {
        List<String> words = words(query);
        if (words.isEmpty() && query != null && !query.isBlank()) return Page.empty(pageable); // only punctuation
        Pageable page = pageable.getSort().isSorted() ? pageable
                : PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), BY_EXPERIENCE);
        Page<Player> found = players.findAll((root, q, cb) -> cb.and(words.stream()
                .map(w -> cb.like(root.get("searchNames"), "%" + w + "%")).toArray(Predicate[]::new)), page);
        if (found.getTotalElements() == 0 && words.size() > 1) {
            found = players.findByInitialAndSurname(words.getFirst().substring(0, 1), words.getLast(),
                    PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        }
        return found.map(PlayerResponse::from);
    }

    /** Must match how V8 builds {@code players.search_names}. Leaves only letters and digits, so no LIKE wildcards. */
    static List<String> words(String query) {
        if (query == null) return List.of();
        return Arrays.stream(query.toLowerCase(Locale.ROOT).replaceAll("['\u2019]", "").split("[^\\p{L}\\p{N}]+"))
                .filter(w -> !w.isEmpty()).toList();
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
