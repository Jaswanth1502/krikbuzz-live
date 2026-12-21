package com.krikbuzz.websocket;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/** Sends to this instance's STOMP broker. */
@Component
public class LocalStompSender {

    private final SimpMessagingTemplate template;

    public LocalStompSender(SimpMessagingTemplate template) {
        this.template = template;
    }

    public void send(LiveMessage m) {
        template.convertAndSend("/topic/matches/" + m.matchId(), m);
    }
}
