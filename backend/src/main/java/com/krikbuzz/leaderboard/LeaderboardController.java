package com.krikbuzz.leaderboard;

import com.krikbuzz.auth.CurrentUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/v1/leaderboard")
public class LeaderboardController {

    private final LeaderboardService service;

    public LeaderboardController(LeaderboardService service) {
        this.service = service;
    }

    /** Public; if a token is sent, the caller's own rank is included as {@code me}. */
    @GetMapping
    public LeaderboardService.Board board(@RequestParam(defaultValue = "GLOBAL") LeaderboardScope scope,
                                          @RequestParam(defaultValue = "0") long ref,
                                          @RequestParam(defaultValue = "0") @Min(0) int page,
                                          @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                          @AuthenticationPrincipal Jwt jwt) {
        if (scope != LeaderboardScope.GLOBAL && ref <= 0) throw new IllegalArgumentException("ref is required");
        return service.board(scope, ref, page, size, jwt == null ? null : CurrentUser.id(jwt));
    }
}
