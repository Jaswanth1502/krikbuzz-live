package com.krikbuzz.match;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MatchRepository extends JpaRepository<Match, Long>, JpaSpecificationExecutor<Match> {

    List<Match> findByStatusIn(Collection<MatchStatus> statuses);

    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "tournament"})
    List<Match> findBySource(MatchSource source);

    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "tournament"})
    Optional<Match> findBySourceAndExternalId(MatchSource source, String externalId);

    boolean existsByHomeTeamIdOrAwayTeamId(Long homeTeamId, Long awayTeamId);

    @EntityGraph(attributePaths = {"homeTeam", "awayTeam", "tournament"})
    Optional<Match> findWithTeamsById(Long id);
}
