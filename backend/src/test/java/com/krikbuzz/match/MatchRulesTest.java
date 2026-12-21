package com.krikbuzz.match;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MatchRulesTest {

    @Test
    void fixedFormatsDefaultTheirLength() {
        assertThat(MatchRules.resolveOvers(MatchFormat.T20, null)).isEqualTo(20);
        assertThat(MatchRules.resolveOvers(MatchFormat.T20, 20)).isEqualTo(20);
        assertThat(MatchRules.resolveOvers(MatchFormat.ODI, null)).isEqualTo(50);
    }

    @Test
    void fixedFormatsRejectOtherLengths() {
        assertThatThrownBy(() -> MatchRules.resolveOvers(MatchFormat.T20, 10)).hasMessageContaining("20 overs");
        assertThatThrownBy(() -> MatchRules.resolveOvers(MatchFormat.ODI, 20)).hasMessageContaining("50 overs");
    }

    @Test
    void testMatchesAreUnlimited() {
        assertThat(MatchRules.resolveOvers(MatchFormat.TEST, null)).isNull();
        assertThatThrownBy(() -> MatchRules.resolveOvers(MatchFormat.TEST, 90)).isInstanceOf(InvalidMatchException.class);
    }

    @Test
    void customNeedsOneToFifty() {
        assertThat(MatchRules.resolveOvers(MatchFormat.CUSTOM, 5)).isEqualTo(5);
        assertThat(MatchRules.resolveOvers(MatchFormat.CUSTOM, 1)).isEqualTo(1);
        assertThat(MatchRules.resolveOvers(MatchFormat.CUSTOM, 50)).isEqualTo(50);
        assertThatThrownBy(() -> MatchRules.resolveOvers(MatchFormat.CUSTOM, null)).isInstanceOf(InvalidMatchException.class);
        assertThatThrownBy(() -> MatchRules.resolveOvers(MatchFormat.CUSTOM, 0)).isInstanceOf(InvalidMatchException.class);
        assertThatThrownBy(() -> MatchRules.resolveOvers(MatchFormat.CUSTOM, 51)).isInstanceOf(InvalidMatchException.class);
    }
}
