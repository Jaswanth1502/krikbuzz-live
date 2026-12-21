package com.krikbuzz.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Generic STOMP test client: optional bearer token on CONNECT, JSON frames collected per destination. */
public final class StompTestClient implements AutoCloseable {

    private final StompSession session;
    private final Map<String, BlockingQueue<JsonNode>> inbox = new ConcurrentHashMap<>();

    public StompTestClient(int port, String bearer, ObjectMapper mapper) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        MappingJackson2MessageConverter conv = new MappingJackson2MessageConverter();
        conv.setObjectMapper(mapper);
        client.setMessageConverter(conv);
        StompHeaders connect = new StompHeaders();
        if (bearer != null) connect.add("Authorization", bearer);
        session = client.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), connect,
                new StompSessionHandlerAdapter() {
                }).get(5, TimeUnit.SECONDS);
    }

    public void subscribe(String destination) throws InterruptedException {
        BlockingQueue<JsonNode> q = inbox.computeIfAbsent(destination, d -> new LinkedBlockingQueue<>());
        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return JsonNode.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                q.add((JsonNode) payload);
            }
        });
        Thread.sleep(200);
    }

    public void send(String destination, Object payload) {
        session.send(destination, payload);
    }

    public JsonNode next(String destination) throws InterruptedException {
        JsonNode n = inbox.get(destination).poll(5, TimeUnit.SECONDS);
        if (n == null) throw new AssertionError("Nothing on " + destination + " within 5s");
        return n;
    }

    public JsonNode poll(String destination, long millis) throws InterruptedException {
        return inbox.get(destination).poll(millis, TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        if (session.isConnected()) session.disconnect();
    }
}
