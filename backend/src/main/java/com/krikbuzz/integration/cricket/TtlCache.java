package com.krikbuzz.integration.cricket;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small in-process TTL cache for provider responses. One backend instance polls the provider on behalf of
 * all users; moving this to Redis is planned when the app runs on more than one instance.
 */
public class TtlCache<V> {

    private record Entry<V>(V value, Instant expiresAt) {
    }

    private final ConcurrentHashMap<String, Entry<V>> entries = new ConcurrentHashMap<>();
    private final Clock clock;

    public TtlCache(Clock clock) {
        this.clock = clock;
    }

    public Optional<V> get(String key) {
        Entry<V> e = entries.get(key);
        if (e == null) return Optional.empty();
        if (!e.expiresAt().isAfter(clock.instant())) {
            entries.remove(key, e);
            return Optional.empty();
        }
        return Optional.of(e.value());
    }

    public void put(String key, V value, Duration ttl) {
        entries.put(key, new Entry<>(value, clock.instant().plus(ttl)));
    }

    public void clear() {
        entries.clear();
    }
}
