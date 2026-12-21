package com.krikbuzz.ai;

/** Gemini call failed or AI is unavailable. Messages are safe to show users and never contain the key. */
public class AiException extends RuntimeException {

    public enum Kind { NOT_CONFIGURED, AUTH_FAILED, RATE_LIMITED, BLOCKED, TRANSIENT, BAD_RESPONSE, USER_LIMIT }

    private final Kind kind;

    public AiException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
