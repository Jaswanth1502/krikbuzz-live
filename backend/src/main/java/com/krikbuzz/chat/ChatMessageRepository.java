package com.krikbuzz.chat;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    @EntityGraph(attributePaths = "user")
    List<ChatMessage> findByMatchIdAndStatusAndIdLessThanOrderByIdDesc(Long matchId, ChatMessageStatus status,
                                                                       Long beforeId, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "match"})
    List<ChatMessage> findByStatusOrderByIdDesc(ChatMessageStatus status, Pageable pageable);
}
