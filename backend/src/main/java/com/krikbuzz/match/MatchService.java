package com.krikbuzz.match;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.common.ConflictException;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.integration.cricket.CricketDataSyncService;
import com.krikbuzz.match.MatchDtos.CategoryMatchesResponse;
import com.krikbuzz.match.MatchDtos.MatchRequest;
import com.krikbuzz.match.MatchDtos.MatchResponse;
import com.krikbuzz.match.MatchDtos.ScoreSummary;
import com.krikbuzz.scoring.MatchScoreState;
import com.krikbuzz.scoring.ScoreSnapshot;
import com.krikbuzz.team.Team;
import com.krikbuzz.team.TeamService;
import com.krikbuzz.tournament.TournamentService;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Order;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class MatchService {

    public static final List<MatchCategory> CATEGORY_ORDER = List.of(
            MatchCategory.INTERNATIONAL,
            MatchCategory.LEAGUES,
            MatchCategory.DOMESTIC,
            MatchCategory.WOMEN,
            MatchCategory.OTHER
    );

    private static final Duration STALE_SCHEDULED_AFTER = Duration.ofHours(12);

    private final MatchRepository matches;
    private final MatchStateRepository states;
    private final ObjectMapper mapper;
    private final TeamService teamService;
    private final TournamentService tournamentService;
    private final ObjectProvider<CricketDataSyncService> syncService;

    public MatchService(MatchRepository matches, MatchStateRepository states, ObjectMapper mapper,
                        TeamService teamService, TournamentService tournamentService,
                        ObjectProvider<CricketDataSyncService> syncService) {
        this.matches = matches;
        this.states = states;
        this.mapper = mapper;
        this.teamService = teamService;
        this.tournamentService = tournamentService;
        this.syncService = syncService;
    }

    public Page<MatchResponse> list(Set<MatchStatus> statuses, MatchSource source, Pageable pageable) {
        return list(statuses, source, null, null, null, false, pageable);
    }

    public Page<MatchResponse> list(Set<MatchStatus> statuses, MatchSource source,
                                    Set<MatchFormat> formats, String q, Pageable pageable) {
        return list(statuses, source, formats, null, q, false, pageable);
    }

    public Page<MatchResponse> list(Set<MatchStatus> statuses, MatchSource source,
                                    Set<MatchFormat> formats, Set<MatchCategory> categories,
                                    String q, boolean liveFirst, Pageable pageable) {
        Specification<Match> spec = buildSpec(statuses, source, formats, categories, q);
        Pageable effectivePageable = pageable;
        if (liveFirst) {
            spec = spec.and(liveFirstOrder());
            effectivePageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        }
        Page<Match> page = matches.findAll(spec, effectivePageable);
        Map<Long, MatchScoreState> stateMap = loadStates(page.getContent().stream().map(Match::getId).toList());
        return page.map(m -> toResponse(m, stateMap.get(m.getId())));
    }

    public List<CategoryMatchesResponse> listByCategory(Set<MatchStatus> statuses, MatchSource source,
                                                        Set<MatchFormat> formats, String q, int perCategory) {
        int clamped = Math.max(0, Math.min(12, perCategory));
        List<CategoryMatchesResponse> out = new ArrayList<>(CATEGORY_ORDER.size());
        for (MatchCategory category : CATEGORY_ORDER) {
            Specification<Match> spec = buildSpec(statuses, source, formats, Set.of(category), q);
            long total = matches.count(spec);
            if (clamped == 0 || total == 0) {
                out.add(new CategoryMatchesResponse(category, total, List.of()));
                continue;
            }
            Specification<Match> ordered = spec.and(liveFirstOrder());
            Page<Match> page = matches.findAll(ordered, PageRequest.of(0, clamped));
            Map<Long, MatchScoreState> stateMap = loadStates(page.getContent().stream().map(Match::getId).toList());
            List<MatchResponse> items = page.getContent().stream()
                    .map(m -> toResponse(m, stateMap.get(m.getId())))
                    .toList();
            out.add(new CategoryMatchesResponse(category, total, items));
        }
        return out;
    }

    private Specification<Match> buildSpec(Set<MatchStatus> statuses, MatchSource source,
                                           Set<MatchFormat> formats, Set<MatchCategory> categories,
                                           String q) {
        Specification<Match> spec = (root, query, cb) -> cb.conjunction();
        if (statuses != null && !statuses.isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("status").in(statuses));
        }
        if (source != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("source"), source));
        }
        if (formats != null && !formats.isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("format").in(formats));
        }
        if (categories != null && !categories.isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("category").in(categories));
        }
        if (q != null && !q.isBlank()) {
            String pattern = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            spec = spec.and((root, query, cb) -> {
                var home = root.join("homeTeam", JoinType.LEFT);
                var away = root.join("awayTeam", JoinType.LEFT);
                var tr = root.join("tournament", JoinType.LEFT);
                return cb.or(
                        cb.like(cb.lower(home.get("name")), pattern),
                        cb.like(cb.lower(away.get("name")), pattern),
                        cb.like(cb.lower(root.get("venue")), pattern),
                        cb.like(cb.lower(tr.get("name")), pattern));
            });
        }
        return spec;
    }

    /**
     * Orders LIVE/PAUSED/INNINGS_BREAK first (0), SCHEDULED next (1, soonest first),
     * COMPLETED/ABANDONED last (2, newest first), with {@code id} ascending as tie-breaker.
     * A SCHEDULED match whose start is long past never got its result from the feed, so it goes to the very end (3).
     * Skipped on count queries.
     */
    private static Specification<Match> liveFirstOrder() {
        Instant longPast = Instant.now().minus(STALE_SCHEDULED_AFTER);
        return (root, query, cb) -> {
            Class<?> rt = query.getResultType();
            if (rt == Long.class || rt == long.class) {
                return cb.conjunction();
            }
            var status = root.get("status");
            Expression<Integer> statusRank = cb.<Integer>selectCase()
                    .when(status.in(MatchStatus.LIVE, MatchStatus.PAUSED, MatchStatus.INNINGS_BREAK), 0)
                    .when(cb.and(cb.equal(status, MatchStatus.SCHEDULED),
                            cb.lessThan(root.<Instant>get("scheduledStart"), longPast)), 3)
                    .when(cb.equal(status, MatchStatus.SCHEDULED), 1)
                    .otherwise(2);

            var scheduledStart = root.<Instant>get("scheduledStart");
            Expression<Integer> nullStartRank = cb.<Integer>selectCase()
                    .when(cb.isNull(scheduledStart), 1)
                    .otherwise(0);

            Expression<Instant> scheduledAsc = cb.<Instant>selectCase()
                    .when(cb.equal(status, MatchStatus.SCHEDULED), scheduledStart)
                    .otherwise(cb.nullLiteral(Instant.class));

            Expression<Instant> otherDesc = cb.<Instant>selectCase()
                    .when(cb.notEqual(status, MatchStatus.SCHEDULED), scheduledStart)
                    .otherwise(cb.nullLiteral(Instant.class));

            List<Order> orders = List.of(
                    cb.asc(statusRank),
                    cb.asc(nullStartRank),
                    cb.asc(scheduledAsc),
                    cb.desc(otherDesc),
                    cb.asc(root.get("id"))
            );
            query.orderBy(orders);
            return cb.conjunction();
        };
    }

    public MatchResponse get(long id) {
        Match m = require(id);
        MatchScoreState st = states.findById(m.getId()).map(this::parseState).orElse(null);
        return toResponse(m, st);
    }

    private Map<Long, MatchScoreState> loadStates(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return states.findAllById(ids).stream()
                .map(s -> Map.entry(s.getMatchId(), parseState(s)))
                .filter(e -> e.getValue() != null)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
    }

    private MatchScoreState parseState(MatchState row) {
        try {
            return mapper.readValue(row.getState(), MatchScoreState.class);
        } catch (Exception e) {
            return null;
        }
    }

    private MatchResponse toResponse(Match m, MatchScoreState st) {
        if (st == null) return MatchResponse.from(m);
        if (st.innings != null && !st.innings.isEmpty()) {
            List<ScoreSummary> lines = st.innings.stream()
                    .map(MatchService::fromInnings)
                    .toList();
            String statusText = st.result != null ? st.result.text() : null;
            return MatchResponse.from(m, statusText, lines);
        }
        ScoreSnapshot snap = st.snapshot;
        if (snap != null) {
            List<ScoreSummary> lines = snap.lines() == null ? List.of() : snap.lines().stream()
                    .map(l -> new ScoreSummary(l.inning(), null, l.runs(), l.wickets(), l.overs()))
                    .toList();
            Instant lastUpdated = st.lastCheckedAt != null ? st.lastCheckedAt : snap.capturedAt();
            Long delayThresholdMs = m.getSource() == MatchSource.CRICKETDATA ? currentDelayThresholdMs() : null;
            return MatchResponse.from(m, snap.statusText(), lines, lastUpdated, delayThresholdMs);
        }
        if (st.lastCheckedAt != null && m.getSource() == MatchSource.CRICKETDATA) {
            return MatchResponse.from(m, null, List.of(), st.lastCheckedAt, currentDelayThresholdMs());
        }
        return MatchResponse.from(m);
    }

    private long currentDelayThresholdMs() {
        CricketDataSyncService svc = syncService.getIfAvailable();
        return svc != null ? svc.scoreDelayThresholdMs() : CricketDataSyncService.MIN_SCORE_DELAY_THRESHOLD.toMillis();
    }

    private static ScoreSummary fromInnings(MatchScoreState.Innings inn) {
        int balls = inn.legalBalls;
        String overs = (balls / 6) + "." + (balls % 6);
        return new ScoreSummary("Innings " + inn.number, inn.battingTeamId, inn.runs, inn.wickets, overs);
    }

    public Match require(long id) {
        return matches.findWithTeamsById(id).orElseThrow(() -> new ResourceNotFoundException("Match", id));
    }

    /** Manually created matches are always SIMULATED; real matches only come from a provider adapter. */
    @Transactional
    public MatchResponse createSimulated(MatchRequest req) {
        Match m = new Match();
        m.setSource(MatchSource.SIMULATED);
        apply(m, req);
        return MatchResponse.from(matches.save(m));
    }

    @Transactional
    public MatchResponse update(long id, MatchRequest req) {
        Match m = require(id);
        requireEditable(m);
        apply(m, req);
        return MatchResponse.from(m);
    }

    @Transactional
    public void delete(long id) {
        Match m = require(id);
        requireEditable(m);
        matches.delete(m);
    }

    private static void requireEditable(Match m) {
        if (m.getSource() != MatchSource.SIMULATED) {
            throw new ConflictException("Matches imported from " + m.getSource() + " cannot be edited");
        }
        if (m.getStatus() != MatchStatus.SCHEDULED) {
            throw new ConflictException("Only SCHEDULED matches can be changed; this match is " + m.getStatus());
        }
    }

    private void apply(Match m, MatchRequest req) {
        if (req.homeTeamId().equals(req.awayTeamId())) {
            throw new InvalidMatchException("A team cannot play itself");
        }
        Team home = teamService.require(req.homeTeamId());
        Team away = teamService.require(req.awayTeamId());
        m.setHomeTeam(home);
        m.setAwayTeam(away);
        m.setFormat(req.format());
        m.setOversPerInnings(MatchRules.resolveOvers(req.format(), req.oversPerInnings()));
        m.setVenue(req.venue() == null || req.venue().isBlank() ? null : req.venue().trim());
        m.setScheduledStart(req.scheduledStart());
        m.setTournament(req.tournamentId() == null ? null : tournamentService.require(req.tournamentId()));
    }
}
