package com.krikbuzz.auth;

/** Login or refresh failed. The message is deliberately generic. */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException(String message) {
        super(message);
    }
}
