package com.krikbuzz.prediction;

import com.krikbuzz.auth.CurrentUser;
import com.krikbuzz.prediction.PredictionDtos.CrowdSummary;
import com.krikbuzz.prediction.PredictionDtos.PredictionHistoryItem;
import com.krikbuzz.prediction.PredictionDtos.PredictionRequest;
import com.krikbuzz.prediction.PredictionDtos.PredictionResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class PredictionController {

    private final PredictionService service;

    public PredictionController(PredictionService service) {
        this.service = service;
    }

    /** Create or change your prediction of one type (PUT is idempotent). 409 once the match has started. */
    @PutMapping("/api/v1/matches/{matchId}/predictions/{type}")
    public PredictionResponse submit(@PathVariable long matchId, @PathVariable PredictionType type,
                                     @Valid @RequestBody PredictionRequest req, @AuthenticationPrincipal Jwt jwt) {
        return service.submit(CurrentUser.id(jwt), matchId, type, req.value());
    }

    @GetMapping("/api/v1/matches/{matchId}/predictions/me")
    public List<PredictionResponse> mine(@PathVariable long matchId, @AuthenticationPrincipal Jwt jwt) {
        return service.mine(CurrentUser.id(jwt), matchId);
    }

    @GetMapping("/api/v1/matches/{matchId}/predictions/summary")
    public CrowdSummary summary(@PathVariable long matchId) {
        return service.crowd(matchId);
    }

    @GetMapping("/api/v1/users/me/predictions")
    public Page<PredictionHistoryItem> history(@AuthenticationPrincipal Jwt jwt, @PageableDefault(size = 20) Pageable pageable) {
        return service.history(CurrentUser.id(jwt), pageable);
    }
}
