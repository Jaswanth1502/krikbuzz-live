package com.krikbuzz.match;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MatchRepository extends JpaRepository<Match, Long> {

    List<Match> findByStatusIn(Collection<MatchStatus> statuses);

    Optional<Match> findBySourceAndExternalId(MatchSource source, String externalId);
}
