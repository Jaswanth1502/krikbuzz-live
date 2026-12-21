package com.krikbuzz.team;

import com.krikbuzz.player.PlayerDtos.PlayerResponse;
import com.krikbuzz.player.PlayerService;
import com.krikbuzz.team.TeamDtos.TeamRequest;
import com.krikbuzz.team.TeamDtos.TeamResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/teams")
public class TeamController {

    private final TeamService teamService;
    private final PlayerService playerService;

    public TeamController(TeamService teamService, PlayerService playerService) {
        this.teamService = teamService;
        this.playerService = playerService;
    }

    @GetMapping
    public Page<TeamResponse> list(@RequestParam(required = false) String q,
                                   @PageableDefault(size = 20, sort = "name") Pageable pageable) {
        return teamService.search(q, pageable);
    }

    @GetMapping("/{id}")
    public TeamResponse get(@PathVariable long id) {
        return teamService.get(id);
    }

    @GetMapping("/{id}/players")
    public List<PlayerResponse> players(@PathVariable long id) {
        teamService.require(id);
        return playerService.byTeam(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public TeamResponse create(@Valid @RequestBody TeamRequest req) {
        return teamService.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public TeamResponse update(@PathVariable long id, @Valid @RequestBody TeamRequest req) {
        return teamService.update(id, req);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void delete(@PathVariable long id) {
        teamService.delete(id);
    }
}
