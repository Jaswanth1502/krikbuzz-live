package com.krikbuzz.integration.cricket;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin view of the CricketData integration (/api/v1/admin/** requires ADMIN). */
@RestController
@RequestMapping("/api/v1/admin/integrations/cricketdata")
public class CricketDataAdminController {

    private final CricketDataProperties props;
    private final ApiUsageService usage;
    private final CricketDataSyncService sync;
    private final ScorecardService scorecards;

    public CricketDataAdminController(CricketDataProperties props, ApiUsageService usage,
                                      CricketDataSyncService sync, ScorecardService scorecards) {
        this.props = props;
        this.usage = usage;
        this.sync = sync;
        this.scorecards = scorecards;
    }

    public record Status(boolean configured, boolean pollingEnabled, String baseUrl, int dailyLimit,
                         int automaticBudget, ApiUsageService.UsageSnapshot usageToday,
                         ScorecardService.RefreshAllowance scorecards) {
    }

    @GetMapping
    public Status status() {
        return new Status(props.isConfigured(), props.pollingEnabled(), props.baseUrl(), props.dailyLimit(),
                props.automaticBudget(), usage.today(CricketDataClient.PROVIDER),
                scorecards.allowance());
    }

    @PostMapping("/sync")
    public ProviderMatchImporter.ImportResult syncNow() {
        return sync.syncCurrentMatches(CricketProvider.RequestPriority.MANUAL);
    }

    /** Re-imports one real match via match_info (toss, winner). {@code externalId} is the provider's match id. */
    @PostMapping("/matches/{externalId}/sync")
    public ProviderMatchImporter.ImportResult syncMatch(@PathVariable String externalId) {
        return sync.syncMatch(externalId);
    }

    /** Fetches and saves one match's full scorecard (counts real hit cost against daily limit). */
    @PostMapping("/matches/{externalId}/scorecard/sync")
    public CricketDataScorecardController.ScorecardResponse syncScorecard(@PathVariable String externalId) {
        return scorecards.fetchForAdmin(externalId);
    }

    @ExceptionHandler(CricketDataException.class)
    ProblemDetail providerFailure(CricketDataException e) {
        HttpStatus status = switch (e.kind()) {
            case NOT_CONFIGURED -> HttpStatus.SERVICE_UNAVAILABLE;
            case QUOTA_EXHAUSTED, RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            default -> HttpStatus.BAD_GATEWAY;
        };
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        pd.setTitle(status.getReasonPhrase());
        pd.setProperty("kind", e.kind().name());
        return pd;
    }
}
