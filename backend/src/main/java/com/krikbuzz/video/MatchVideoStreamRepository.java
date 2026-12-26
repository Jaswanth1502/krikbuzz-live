package com.krikbuzz.video;

import com.krikbuzz.match.MatchStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface MatchVideoStreamRepository extends JpaRepository<MatchVideoStream, Long> {

    /** Streams of matches in one of the given states, newest match first. */
    @Query("""
            select s from MatchVideoStream s, Match m
            where m.id = s.matchId and m.status in :statuses
            order by m.scheduledStart desc nulls last, m.id desc""")
    List<MatchVideoStream> findByMatchStatusIn(Collection<MatchStatus> statuses, Pageable limit);
}
