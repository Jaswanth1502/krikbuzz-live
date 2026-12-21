package com.krikbuzz.websocket;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Single-instance mode (default): no Redis needed. */
@Component
@ConditionalOnProperty(name = "krikbuzz.realtime.redis-relay", havingValue = "false", matchIfMissing = true)
public class LocalLiveRelay implements LiveRelay {

    private final LocalStompSender sender;

    public LocalLiveRelay(LocalStompSender sender) {
        this.sender = sender;
    }

    @Override
    public void publish(LiveMessage message) {
        sender.send(message);
    }
}
