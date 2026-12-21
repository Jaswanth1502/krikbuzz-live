package com.krikbuzz.websocket;

/** Delivers a committed live message to subscribers (locally, or via Redis to every instance). */
public interface LiveRelay {

    void publish(LiveMessage message);
}
