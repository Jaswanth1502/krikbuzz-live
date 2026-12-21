package com.krikbuzz.match;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface MatchStateRepository extends JpaRepository<MatchState, Long> {

    /** Row lock that serializes every writer of one match's event stream. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from MatchState s where s.matchId = :matchId")
    Optional<MatchState> findForUpdate(Long matchId);
}
