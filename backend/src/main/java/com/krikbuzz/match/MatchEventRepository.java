package com.krikbuzz.match;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface MatchEventRepository extends JpaRepository<MatchEvent, Long> {

    List<MatchEvent> findByMatchIdAndSequenceGreaterThanOrderBySequenceAsc(Long matchId, long afterSequence);

    List<MatchEvent> findByMatchIdAndSequenceGreaterThanOrderBySequenceAsc(Long matchId, long afterSequence,
                                                                         Pageable pageable);

    List<MatchEvent> findByMatchIdAndEventTypeOrderBySequenceAsc(Long matchId, MatchEventType eventType);

    boolean existsByMatchIdAndSourceAndExternalEventId(Long matchId, MatchSource source, String externalEventId);

    @Query("select coalesce(max(e.sequence), 0) from MatchEvent e where e.match.id = :matchId")
    long findMaxSequence(Long matchId);
}
