package com.krikbuzz.chat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sliding-window limiter per user (default 5 messages / 10 s). In-process; with several instances behind a
 * load balancer this becomes per-instance, which is acceptable for chat (documented in TECHNICAL_DECISIONS).
 */
@Component
public class ChatRateLimiter {

    private final int maxMessages;
    private final long windowMillis;
    private final Clock clock;
    private final ConcurrentHashMap<Long, Deque<Long>> windows = new ConcurrentHashMap<>();

    public ChatRateLimiter(@Value("${krikbuzz.chat.max-messages:5}") int maxMessages,
                           @Value("${krikbuzz.chat.window-seconds:10}") int windowSeconds, Clock clock) {
        this.maxMessages = maxMessages;
        this.windowMillis = windowSeconds * 1000L;
        this.clock = clock;
    }

    /** Records an attempt; returns false when the user is over the limit. */
    public boolean tryAcquire(long userId) {
        long now = clock.millis();
        Deque<Long> q = windows.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() >= windowMillis) q.pollFirst();
            if (q.size() >= maxMessages) return false;
            q.addLast(now);
            return true;
        }
    }
}
