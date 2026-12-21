package com.krikbuzz.chat;

/** Message refused (moderation or rate limit). {@code rateLimited} maps to HTTP 429, otherwise 400. */
public class ChatRejectedException extends RuntimeException {

    private final boolean rateLimited;

    public ChatRejectedException(String message, boolean rateLimited) {
        super(message);
        this.rateLimited = rateLimited;
    }

    public boolean isRateLimited() {
        return rateLimited;
    }
}
