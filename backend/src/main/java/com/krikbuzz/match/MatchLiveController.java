package com.krikbuzz.match;

import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.scoring.MatchScoreState;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** Public live data: current state and event replay (used for reconnection). */
@RestController
@Validated
@RequestMapping("/api/v1/matches/{matchId}")
public class MatchLiveController {

    private final MatchEventStore store;
    private final MatchEventRepository events;
    private final MatchRepository matches;

    public MatchLiveController(MatchEventStore store, MatchEventRepository events, MatchRepository matches) {
        this.store = store;
        this.events = events;
        this.matches = matches;
    }

    public record StateResponse(long matchId, long lastSequence, MatchScoreState state) {
    }

    public record EventResponse(long sequence, MatchEventType type, MatchSource source, Instant occurredAt,
                                String payload) {
    }

    @GetMapping("/state")
    public StateResponse state(@PathVariable long matchId) {
        requireMatch(matchId);
        MatchScoreState s = store.currentState(matchId);
        if (s == null) throw new ResourceNotFoundException("State for match", matchId);
        return new StateResponse(matchId, store.lastSequence(matchId), s);
    }

    /** Events with sequence &gt; afterSeq, oldest first. Clients pass the last sequence they saw. */
    @GetMapping("/events")
    public List<EventResponse> events(@PathVariable long matchId,
                                      @RequestParam(defaultValue = "0") @Min(0) long afterSeq,
                                      @RequestParam(defaultValue = "500") @Min(1) @Max(1000) int limit) {
        requireMatch(matchId);
        return events.findByMatchIdAndSequenceGreaterThanOrderBySequenceAsc(matchId, afterSeq, PageRequest.of(0, limit))
                .stream()
                .map(e -> new EventResponse(e.getSequence(), e.getEventType(), e.getSource(), e.getOccurredAt(),
                        e.getPayload()))
                .toList();
    }

    private void requireMatch(long matchId) {
        if (!matches.existsById(matchId)) throw new ResourceNotFoundException("Match", matchId);
    }
}
