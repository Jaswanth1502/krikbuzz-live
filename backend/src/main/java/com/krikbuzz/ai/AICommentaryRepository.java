package com.krikbuzz.ai;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AICommentaryRepository extends JpaRepository<AICommentary, Long> {

    List<AICommentary> findByMatchIdAndCommentaryTypeInOrderByIdDesc(Long matchId, Collection<CommentaryType> types,
                                                                    Pageable pageable);

    Optional<AICommentary> findByMatchIdAndCommentaryTypeAndInningsNumber(Long matchId, CommentaryType type,
                                                                          Short inningsNumber);

    Optional<AICommentary> findFirstByMatchIdAndCommentaryTypeOrderByIdDesc(Long matchId, CommentaryType type);

    boolean existsByMatchIdAndEventSequenceAndCommentaryType(Long matchId, Long eventSequence, CommentaryType type);
}
