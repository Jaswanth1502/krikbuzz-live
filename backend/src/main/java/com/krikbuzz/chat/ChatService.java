package com.krikbuzz.chat;

import com.krikbuzz.chat.ChatDtos.ChatEvent;
import com.krikbuzz.chat.ChatDtos.ChatMessageView;
import com.krikbuzz.common.ResourceNotFoundException;
import com.krikbuzz.match.Match;
import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.regex.Pattern;

@Service
public class ChatService {

    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n]]");

    private final ChatMessageRepository messages;
    private final MatchRepository matches;
    private final UserRepository users;
    private final List<ChatModerator> moderators;
    private final ChatRateLimiter limiter;
    private final ApplicationEventPublisher publisher;
    private final SimpMessagingTemplate stomp;
    private final TransactionTemplate tx;

    public ChatService(ChatMessageRepository messages, MatchRepository matches, UserRepository users,
                       List<ChatModerator> moderators, ChatRateLimiter limiter, ApplicationEventPublisher publisher,
                       SimpMessagingTemplate stomp, PlatformTransactionManager txManager) {
        this.messages = messages;
        this.matches = matches;
        this.users = users;
        this.moderators = moderators;
        this.limiter = limiter;
        this.publisher = publisher;
        this.stomp = stomp;
        this.tx = new TransactionTemplate(txManager);
    }

    /**
     * Validate → rate-limit → moderate → persist; broadcast happens after commit. Moderation (which may call
     * Gemini) runs before the transaction so a slow model never holds a database connection.
     */
    public ChatMessageView post(long userId, long matchId, String rawContent) {
        String content = CONTROL.matcher(rawContent).replaceAll("").strip();
        if (content.isEmpty()) throw new ChatRejectedException("Message is empty", false);
        if (content.length() > 500) throw new ChatRejectedException("Message is longer than 500 characters", false);
        if (!matches.existsById(matchId)) throw new ResourceNotFoundException("Match", matchId);
        if (!users.existsById(userId)) throw new ResourceNotFoundException("User", userId);
        if (!limiter.tryAcquire(userId)) {
            throw new ChatRejectedException("You're sending messages too fast; wait a few seconds", true);
        }
        ChatModerator.Verdict verdict = ChatModerator.Verdict.ALLOW;
        for (ChatModerator m : moderators) {
            verdict = m.review(content);
            if (verdict.decision() != ChatModerator.Decision.ALLOW) break;
        }
        if (verdict.decision() == ChatModerator.Decision.REJECT) throw new ChatRejectedException(verdict.reason(), false);
        final ChatModerator.Verdict finalVerdict = verdict;
        return tx.execute(st -> persist(userId, matchId, content, finalVerdict));
    }

    private ChatMessageView persist(long userId, long matchId, String content, ChatModerator.Verdict verdict) {
        Match match = matches.findById(matchId).orElseThrow(() -> new ResourceNotFoundException("Match", matchId));
        User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User", userId));
        ChatMessage msg = new ChatMessage();
        msg.setMatch(match);
        msg.setUser(user);
        msg.setContent(content);
        if (verdict.decision() == ChatModerator.Decision.FLAG) {
            msg.setStatus(ChatMessageStatus.FLAGGED);
            msg.setModerationReason(verdict.reason());
        }
        ChatMessageView view = ChatMessageView.from(messages.saveAndFlush(msg));
        if (msg.getStatus() == ChatMessageStatus.VISIBLE) {
            publisher.publishEvent(new ChatCommitted(matchId, new ChatEvent(ChatEvent.Kind.MESSAGE, view.publicView(), null)));
        }
        return view;
    }

    @Transactional(readOnly = true)
    public List<ChatMessageView> history(long matchId, Long beforeId, int limit) {
        if (!matches.existsById(matchId)) throw new ResourceNotFoundException("Match", matchId);
        long before = beforeId == null ? Long.MAX_VALUE : beforeId;
        return messages.findByMatchIdAndStatusAndIdLessThanOrderByIdDesc(matchId, ChatMessageStatus.VISIBLE, before,
                PageRequest.of(0, limit)).stream().map(m -> ChatMessageView.from(m).publicView()).toList();
    }

    @Transactional(readOnly = true)
    public List<ChatMessageView> flagged(int limit) {
        return messages.findByStatusOrderByIdDesc(ChatMessageStatus.FLAGGED, PageRequest.of(0, limit)).stream()
                .map(ChatMessageView::from).toList();
    }

    /** Admin moderation. Hiding a visible message tells subscribers to remove it. */
    @Transactional
    public ChatMessageView setStatus(long messageId, ChatMessageStatus status, String reason) {
        ChatMessage m = messages.findById(messageId).orElseThrow(() -> new ResourceNotFoundException("Chat message", messageId));
        ChatMessageStatus before = m.getStatus();
        m.setStatus(status);
        m.setModerationReason(reason);
        long matchId = m.getMatch().getId();
        ChatMessageView view = ChatMessageView.from(m);
        if (before == ChatMessageStatus.VISIBLE && status != ChatMessageStatus.VISIBLE) {
            publisher.publishEvent(new ChatCommitted(matchId, new ChatEvent(ChatEvent.Kind.REMOVED, null, messageId)));
        } else if (before != ChatMessageStatus.VISIBLE && status == ChatMessageStatus.VISIBLE) {
            publisher.publishEvent(new ChatCommitted(matchId, new ChatEvent(ChatEvent.Kind.MESSAGE, view.publicView(), null)));
        }
        return view;
    }

    public record ChatCommitted(long matchId, ChatEvent event) {
    }

    @TransactionalEventListener
    public void broadcast(ChatCommitted c) {
        stomp.convertAndSend("/topic/matches/" + c.matchId() + "/chat", c.event());
    }
}
