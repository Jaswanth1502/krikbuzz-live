package com.krikbuzz.ai;

import com.krikbuzz.auth.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Gemini-backed features. All answers are grounded in stored match data (see {@link MatchContextBuilder}). */
@RestController
@Validated
public class AiController {

    private final AiService ai;

    public AiController(AiService ai) {
        this.ai = ai;
    }

    @GetMapping("/api/v1/ai/status")
    public AiService.Status status() {
        return ai.status();
    }

    @PostMapping("/api/v1/matches/{matchId}/ask")
    public AiService.Answer ask(@PathVariable long matchId, @Valid @RequestBody AiDtos.AskRequest req,
                                @AuthenticationPrincipal Jwt jwt) {
        return ai.ask(CurrentUser.id(jwt), matchId, req.question());
    }

    @GetMapping("/api/v1/matches/{matchId}/ai/commentary")
    public List<AiService.CommentaryView> commentary(@PathVariable long matchId,
                                                     @RequestParam(defaultValue = "30") @Min(1) @Max(100) int limit) {
        return ai.recentCommentary(matchId, limit);
    }

    /** Anyone may read a stored summary; only a signed-in user's request may trigger generation. */
    @GetMapping("/api/v1/matches/{matchId}/ai/summary/{innings}")
    public AiService.CommentaryView summary(@PathVariable long matchId, @PathVariable @Min(1) @Max(4) int innings,
                                            @AuthenticationPrincipal Jwt jwt) {
        return ai.inningsSummary(matchId, innings, jwt != null);
    }

    @PostMapping("/api/v1/matches/{matchId}/ai/insights")
    public AiService.CommentaryView insights(@PathVariable long matchId, @AuthenticationPrincipal Jwt jwt) {
        return ai.insights(CurrentUser.id(jwt), matchId);
    }
}
