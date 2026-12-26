package com.krikbuzz.match;

import com.krikbuzz.match.MatchDtos.CategoryMatchesResponse;
import com.krikbuzz.match.MatchDtos.MatchRequest;
import com.krikbuzz.match.MatchDtos.MatchResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
import java.util.Set;

@RestController
@RequestMapping("/api/v1/matches")
public class MatchController {

    private final MatchService matchService;

    public MatchController(MatchService matchService) {
        this.matchService = matchService;
    }

    /** e.g. {@code /api/v1/matches?status=LIVE&category=LEAGUES&format=T20&liveFirst=true} */
    @GetMapping
    public Page<MatchResponse> list(@RequestParam(required = false) Set<MatchStatus> status,
                                    @RequestParam(required = false) MatchSource source,
                                    @RequestParam(required = false) Set<MatchFormat> format,
                                    @RequestParam(required = false) Set<MatchCategory> category,
                                    @RequestParam(required = false) String q,
                                    @RequestParam(defaultValue = "false") boolean liveFirst,
                                    @PageableDefault(size = 20, sort = "scheduledStart", direction = Sort.Direction.DESC)
                                    Pageable pageable) {
        return matchService.list(status, source, format, category, q, liveFirst, pageable);
    }

    /** Returns all five categories in order with totals and up to {@code perCategory} (0..12) live-first matches. */
    @GetMapping("/by-category")
    public List<CategoryMatchesResponse> byCategory(@RequestParam(required = false) Set<MatchStatus> status,
                                                    @RequestParam(required = false) MatchSource source,
                                                    @RequestParam(required = false) Set<MatchFormat> format,
                                                    @RequestParam(required = false) String q,
                                                    @RequestParam(defaultValue = "6") int perCategory) {
        return matchService.listByCategory(status, source, format, q, perCategory);
    }

    @GetMapping("/{id}")
    public MatchResponse get(@PathVariable long id) {
        return matchService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public MatchResponse create(@Valid @RequestBody MatchRequest req) {
        return matchService.createSimulated(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MatchResponse update(@PathVariable long id, @Valid @RequestBody MatchRequest req) {
        return matchService.update(id, req);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void delete(@PathVariable long id) {
        matchService.delete(id);
    }
}
