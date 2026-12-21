package com.krikbuzz.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class ChatDtos {

    private ChatDtos() {
    }

    public record ChatRequest(@NotBlank @Size(max = 500) String content) {
    }

    public record ChatMessageView(Long id, Long matchId, Long userId, String username, String displayName,
                                  String content, ChatMessageStatus status, String moderationReason, Instant createdAt) {
        public static ChatMessageView from(ChatMessage m) {
            return new ChatMessageView(m.getId(), m.getMatch().getId(), m.getUser().getId(), m.getUser().getUsername(),
                    m.getUser().getDisplayName(), m.getContent(), m.getStatus(), m.getModerationReason(),
                    m.getCreatedAt());
        }

        /** Public view never exposes moderation details. */
        public ChatMessageView publicView() {
            return new ChatMessageView(id, matchId, userId, username, displayName, content, status, null, createdAt);
        }
    }

    /** What /topic/matches/{id}/chat subscribers receive. */
    public record ChatEvent(Kind kind, ChatMessageView message, Long removedId) {
        public enum Kind { MESSAGE, REMOVED }
    }
}
