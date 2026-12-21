package com.krikbuzz.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;

/**
 * Multi-instance mode: the instance that commits an event publishes it to Redis; every instance (including the
 * publisher) forwards it to its own STOMP subscribers. Enabled with REALTIME_REDIS_RELAY=true.
 */
@Configuration
@ConditionalOnProperty(name = "krikbuzz.realtime.redis-relay", havingValue = "true")
public class RedisLiveRelay implements LiveRelay {

    static final String CHANNEL = "krikbuzz:live";
    private static final Logger log = LoggerFactory.getLogger(RedisLiveRelay.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public RedisLiveRelay(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    @Override
    public void publish(LiveMessage message) {
        try {
            redis.convertAndSend(CHANNEL, mapper.writeValueAsString(message));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Bean
    RedisMessageListenerContainer liveRelayListener(RedisConnectionFactory factory, LocalStompSender sender) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        // Dispatch on a single thread so messages keep their publish order (the default executor is concurrent).
        container.setTaskExecutor(java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "live-relay");
            t.setDaemon(true);
            return t;
        }));
        container.addMessageListener((msg, pattern) -> {
            try {
                sender.send(mapper.readValue(new String(msg.getBody(), StandardCharsets.UTF_8), LiveMessage.class));
            } catch (Exception e) {
                log.warn("Dropping malformed live message from Redis: {}", e.getMessage());
            }
        }, new ChannelTopic(CHANNEL));
        return container;
    }
}
