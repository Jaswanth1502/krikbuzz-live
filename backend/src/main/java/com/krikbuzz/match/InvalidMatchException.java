package com.krikbuzz.match;

/** A match request that breaks cricket or configuration rules (HTTP 400). */
public class InvalidMatchException extends RuntimeException {

    public InvalidMatchException(String message) {
        super(message);
    }
}
