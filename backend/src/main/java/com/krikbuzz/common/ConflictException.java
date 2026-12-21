package com.krikbuzz.common;

/** The request conflicts with current state (duplicate, illegal transition, locked resource). */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
