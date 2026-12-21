package com.krikbuzz.websocket;

import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.lang.reflect.Type;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Real STOMP client used by tests: connects to /ws and collects LiveMessages from one match topic. */
final class LiveClient implements AutoCloseable {

    final BlockingQueue<LiveMessage> received = new LinkedBlockingQueue<>();
    private final StompSession session;

    LiveClient(int port, long matchId, ObjectMapper mapper) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(mapper);
        client.setMessageConverter(converter);
        session = client.connectAsync("ws://localhost:" + port + "/ws", new StompSessionHandlerAdapter() {
        }).get(5, TimeUnit.SECONDS);
        session.subscribe("/topic/matches/" + matchId, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return LiveMessage.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                received.add((LiveMessage) payload);
            }
        });
        Thread.sleep(200); // let the SUBSCRIBE frame reach the broker
    }

    LiveMessage next() throws InterruptedException {
        LiveMessage m = received.poll(5, TimeUnit.SECONDS);
        if (m == null) throw new AssertionError("No live message within 5s");
        return m;
    }

    @Override
    public void close() {
        if (session.isConnected()) session.disconnect();
    }
}
