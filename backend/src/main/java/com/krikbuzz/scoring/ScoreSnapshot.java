package com.krikbuzz.scoring;

import java.time.Instant;
import java.util.List;

/**
 * Latest provider-reported score of a real match (CricketData gives score lines, not balls).
 * Kept separate from the ball-by-ball innings so real and simulated data are never mixed.
 */
public record ScoreSnapshot(String provider, String statusText, List<Line> lines, Instant capturedAt) {

    public record Line(String inning, int runs, int wickets, String overs) {
    }
}
