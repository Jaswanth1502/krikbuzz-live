package com.krikbuzz.scoring;

/** An event that is invalid in the current state (wrong batter, illegal dismissal, innings over, ...). */
public class ScoringException extends RuntimeException {

    public ScoringException(String message) {
        super(message);
    }
}
