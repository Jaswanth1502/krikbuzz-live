package com.krikbuzz.integration.cricket;

import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchCategory;
import com.krikbuzz.match.MatchCategoryClassifier;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchLifecycle;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.match.MatchSource;
import com.krikbuzz.match.MatchStatus;
import com.krikbuzz.match.TossDecision;
import com.krikbuzz.team.Team;
import com.krikbuzz.team.TeamRepository;
import com.krikbuzz.tournament.Tournament;
import com.krikbuzz.tournament.TournamentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Maps provider matches onto our Match/Team rows using (external_source, external_id). Idempotent: re-importing
 * the same snapshot changes nothing. Publishes {@link ProviderSnapshotReceived} for the event pipeline.
 */
@Service
public class ProviderMatchImporter {

    private static final Logger log = LoggerFactory.getLogger(ProviderMatchImporter.class);

    private final MatchRepository matches;
    private final TeamRepository teams;
    private final TournamentRepository tournaments;
    private final ApplicationEventPublisher events;

    public ProviderMatchImporter(MatchRepository matches, TeamRepository teams,
                                 TournamentRepository tournaments, ApplicationEventPublisher events) {
        this.matches = matches;
        this.teams = teams;
        this.tournaments = tournaments;
        this.events = events;
    }

    public record ImportResult(int received, int created, int updated, int skipped) {
    }

    @Transactional
    public ImportResult importAll(List<ProviderMatch> provided) {
        int created = 0, updated = 0, skipped = 0;
        for (ProviderMatch pm : provided) {
            switch (importOne(pm)) {
                case CREATED -> created++;
                case UPDATED -> updated++;
                case UNCHANGED -> { }
                case SKIPPED -> skipped++;
            }
        }
        return new ImportResult(provided.size(), created, updated, skipped);
    }

    enum Outcome { CREATED, UPDATED, UNCHANGED, SKIPPED }

    Outcome importOne(ProviderMatch pm) {
        if (pm.teams().size() != 2 || pm.teams().get(0).equalsIgnoreCase(pm.teams().get(1))) {
            log.info("Skipping {} match {}: expected two distinct teams, got {}", pm.provider(), pm.externalId(), pm.teams());
            return Outcome.SKIPPED;
        }
        MatchSource source = MatchSource.valueOf(pm.provider());
        Match m = matches.findBySourceAndExternalId(source, pm.externalId()).orElse(null);
        boolean isNew = m == null;
        if (isNew) {
            m = new Match();
            m.setSource(source);
            m.setExternalId(pm.externalId());
            m.setHomeTeam(team(pm.provider(), pm.teams().get(0), pm.teamInfo()));
            m.setAwayTeam(team(pm.provider(), pm.teams().get(1), pm.teamInfo()));
            m.setFormat(pm.format());
            m.setOversPerInnings(defaultOvers(pm.format()));
        } else {
            enrichTeam(m.getHomeTeam(), pm.teamInfo());
            enrichTeam(m.getAwayTeam(), pm.teamInfo());
            if (m.getOversPerInnings() == null && defaultOvers(pm.format()) != null) {
                m.setOversPerInnings(defaultOvers(pm.format()));
            }
        }
        boolean changed = isNew;
        if (m.getTournament() == null && pm.seriesId() != null && pm.seriesName() != null) {
            m.setTournament(tournament(pm.provider(), pm.seriesId(), pm.seriesName(), pm.format()));
            changed = true;
        }
        String seriesForCategory = pm.seriesName() != null
                ? pm.seriesName()
                : (m.getTournament() != null ? m.getTournament().getName() : null);
        MatchCategory category = MatchCategoryClassifier.classify(
                m.getSource(), m.getFormat(), seriesForCategory,
                m.getHomeTeam().getName(), m.getAwayTeam().getName());
        if (category != m.getCategory()) {
            m.setCategory(category);
            changed = true;
        }
        MatchStatus previousStatus = m.getStatus();
        changed |= set(m.getVenue(), pm.venue(), m::setVenue);
        if (pm.startTime() != null && !pm.startTime().equals(m.getScheduledStart())) {
            m.setScheduledStart(pm.startTime());
            changed = true;
        }
        if (m.getTossWinner() == null) {
            Team tossWinner = teamNamed(pm.tossWinner(), m.getHomeTeam(), m.getAwayTeam());
            TossDecision decision = tossDecision(pm.tossChoice());
            if (tossWinner != null && decision != null) {
                m.setTossWinner(tossWinner);
                m.setTossDecision(decision);
                changed = true;
            }
        }
        MatchStatus status = status(pm, m.getStatus());
        if (status != m.getStatus()) {
            m.setStatus(status);
            changed = true;
        }
        if (status == MatchStatus.COMPLETED) {
            changed |= set(m.getResultText(), pm.statusText(), m::setResultText);
            if (m.getWinner() == null) {
                Team winner = teamNamed(pm.matchWinner(), m.getHomeTeam(), m.getAwayTeam());
                m.setWinner(winner != null ? winner : winnerFrom(pm.statusText(), m.getHomeTeam(), m.getAwayTeam()));
                changed |= m.getWinner() != null;
            }
        }
        MatchStatus before = isNew ? null : previousStatus;
        m = matches.save(m);
        // before the lifecycle events: settling predictions on completion reads the final score
        events.publishEvent(new ProviderSnapshotReceived(m.getId(), pm));
        if (status != before && status == MatchStatus.LIVE) events.publishEvent(new MatchLifecycle.WentLive(m.getId()));
        if (status != before && status == MatchStatus.COMPLETED) {
            if (before == MatchStatus.SCHEDULED || before == null) events.publishEvent(new MatchLifecycle.WentLive(m.getId()));
            events.publishEvent(new MatchLifecycle.Completed(m.getId()));
        }
        return isNew ? Outcome.CREATED : changed ? Outcome.UPDATED : Outcome.UNCHANGED;
    }

    /** Only explicit provider flags move a match to LIVE or COMPLETED; otherwise the current status is kept. */
    static MatchStatus status(ProviderMatch pm, MatchStatus current) {
        if (Boolean.TRUE.equals(pm.ended())) return MatchStatus.COMPLETED;
        if (Boolean.TRUE.equals(pm.started())) return MatchStatus.LIVE;
        if (pm.started() == null && !pm.scores().isEmpty() && current == MatchStatus.SCHEDULED) return MatchStatus.LIVE;
        return current;
    }

    /** Provider names can differ in case from the team list (CricketData sends e.g. "kerala" for "Kerala"). */
    static Team teamNamed(String name, Team home, Team away) {
        if (name == null) return null;
        String n = name.trim();
        if (home.getName().equalsIgnoreCase(n)) return home;
        if (away.getName().equalsIgnoreCase(n)) return away;
        return null;
    }

    static TossDecision tossDecision(String choice) {
        if (choice == null) return null;
        return switch (choice.trim().toLowerCase(Locale.ROOT)) {
            case "bat", "batting" -> TossDecision.BAT;
            case "bowl", "bowling", "field", "fielding" -> TossDecision.BOWL;
            default -> null;
        };
    }

    /** "India won by 5 wickets" -> India. Only an exact "<team name> won" prefix counts; otherwise unknown (null). */
    static Team winnerFrom(String statusText, Team home, Team away) {
        if (statusText == null) return null;
        String s = statusText.trim().toLowerCase(Locale.ROOT);
        for (Team t : List.of(home, away)) {
            if (s.startsWith(t.getName().toLowerCase(Locale.ROOT) + " won")) return t;
        }
        return null;
    }

    private Team team(String provider, String name, List<ProviderMatch.TeamInfo> infoList) {
        String key = name.trim().toLowerCase(Locale.ROOT);
        Team t = teams.findByExternalSourceAndExternalId(provider, key).orElseGet(() -> {
            Team nt = new Team();
            nt.setName(name.trim());
            nt.setShortName(shortName(name));
            nt.setExternalSource(provider);
            nt.setExternalId(key);
            return teams.save(nt);
        });
        enrichTeam(t, infoList);
        return t;
    }

    private void enrichTeam(Team t, List<ProviderMatch.TeamInfo> infoList) {
        if (infoList == null || infoList.isEmpty()) return;
        for (ProviderMatch.TeamInfo ti : infoList) {
            if (ti.name() != null && ti.name().equalsIgnoreCase(t.getName())) {
                boolean dirty = false;
                if (ti.shortName() != null && ti.shortName().length() >= 2 && ti.shortName().length() <= 10
                        && !ti.shortName().equals(t.getShortName())) {
                    t.setShortName(ti.shortName());
                    dirty = true;
                }
                if (t.getLogoUrl() == null && ti.logoUrl() != null && !ti.logoUrl().isBlank()) {
                    t.setLogoUrl(ti.logoUrl());
                    dirty = true;
                }
                if (dirty) teams.save(t);
                break;
            }
        }
    }

    private Tournament tournament(String provider, String seriesId, String name, MatchFormat format) {
        return tournaments.findByExternalSourceAndExternalId(provider, seriesId).orElseGet(() -> {
            Tournament tr = new Tournament();
            tr.setName(name.length() > 200 ? name.substring(0, 200) : name);
            tr.setFormat(format == null ? MatchFormat.CUSTOM : format);
            tr.setExternalSource(provider);
            tr.setExternalId(seriesId);
            return tournaments.save(tr);
        });
    }

    private static Integer defaultOvers(MatchFormat format) {
        if (format == null) return null;
        return switch (format) {
            case T20 -> 20;
            case ODI -> 50;
            default -> null;
        };
    }

    /** "Royal Challengers Bengaluru" -> "RCB"; single words -> first 3 letters. */
    static String shortName(String name) {
        String[] words = name.trim().split("\\s+");
        String code = words.length > 1
                ? Arrays.stream(words).filter(w -> !w.isEmpty() && Character.isLetterOrDigit(w.charAt(0)))
                    .map(w -> String.valueOf(w.charAt(0))).collect(Collectors.joining())
                : words[0].replaceAll("[^A-Za-z0-9]", "");
        code = code.toUpperCase(Locale.ROOT);
        if (words.length == 1) code = code.substring(0, Math.min(3, code.length()));
        if (code.length() < 2) code = (code + "XX").substring(0, 2);
        return code.substring(0, Math.min(10, code.length()));
    }

    private static boolean set(String current, String next, java.util.function.Consumer<String> setter) {
        if (next == null || next.equals(current)) return false;
        setter.accept(next);
        return true;
    }
}
