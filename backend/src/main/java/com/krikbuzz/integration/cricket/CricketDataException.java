package com.krikbuzz.integration.cricket;

/** A CricketData call failed. {@code retryable} is true only for transient failures (timeouts, 5xx). */
public class CricketDataException extends RuntimeException {

    public enum Kind { NOT_CONFIGURED, QUOTA_EXHAUSTED, AUTH_FAILED, RATE_LIMITED, PROVIDER_ERROR, TRANSIENT, BAD_RESPONSE }

    private final Kind kind;

    public CricketDataException(Kind kind, String message) {
        this(kind, message, null);
    }

    public CricketDataException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    public boolean retryable() {
        return kind == Kind.TRANSIENT;
    }
}
