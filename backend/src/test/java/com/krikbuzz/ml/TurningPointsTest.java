package com.krikbuzz.ml;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TurningPointsTest {

    @Test
    void picksLargestSwingsAboveThreshold() {
        var s = List.of(new WinProbabilityController.Point(1, 0.50), new WinProbabilityController.Point(2, 0.52),
                new WinProbabilityController.Point(3, 0.30), new WinProbabilityController.Point(4, 0.33),
                new WinProbabilityController.Point(5, 0.45));
        var tp = WinProbabilityController.turningPoints(s);
        assertThat(tp).extracting(WinProbabilityController.TurningPoint::sequence).containsExactly(3L, 5L);
        assertThat(tp.getFirst().swing()).isEqualTo(-0.22);
    }
}
