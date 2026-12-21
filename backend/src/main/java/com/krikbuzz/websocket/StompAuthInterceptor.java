package com.krikbuzz.websocket;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.stereotype.Component;

/**
 * Authenticates STOMP sessions from an {@code Authorization: Bearer <jwt>} header on CONNECT. Without a header
 * the session is anonymous (may subscribe to public topics, cannot send). An invalid token is refused.
 */
@Component
public class StompAuthInterceptor implements ChannelInterceptor {

    private final JwtDecoder decoder;
    private final JwtAuthenticationConverter converter = new JwtAuthenticationConverter();

    public StompAuthInterceptor(JwtDecoder decoder) {
        this.decoder = decoder;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor acc = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (acc == null || acc.getCommand() != StompCommand.CONNECT) return message;
        String header = acc.getFirstNativeHeader("Authorization");
        if (header == null || header.isBlank()) return message;
        if (!header.startsWith("Bearer ")) throw new IllegalArgumentException("Unsupported authorization header");
        try {
            acc.setUser(converter.convert(decoder.decode(header.substring(7).trim())));
        } catch (JwtException e) {
            throw new IllegalArgumentException("Invalid token");
        }
        return message;
    }
}
