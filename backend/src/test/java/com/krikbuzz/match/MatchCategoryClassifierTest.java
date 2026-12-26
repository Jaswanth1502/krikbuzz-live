package com.krikbuzz.match;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class MatchCategoryClassifierTest {

    @ParameterizedTest
    @CsvSource({
            "England tour of South Africa, South Africa, England, TEST, INTERNATIONAL",
            "ICC Under-19 World Cup, India U19, Australia U19, ODI, INTERNATIONAL",
            "India Women tour of South Africa, South Africa Women, India Women, T20, WOMEN",
            "Womens Big Bash League, Sydney Sixers Women, Perth Scorchers Women, T20, WOMEN",
            "Big Bash League 2026-27, Sydney Sixers, Brisbane Heat, T20, LEAGUES",
            "International League T20, Dubai Capitals, MI Emirates, T20, LEAGUES",
            "Vijay Hazare Trophy Elite 2026-27, Karnataka, Kerala, ODI, DOMESTIC",
            "Dhaka Premier Division, Abahani, Mohammedan, ODI, DOMESTIC",
            "Super50 Cup, Barbados, Jamaica, ODI, DOMESTIC",
            ", Unknown XI, Another XI, T20, OTHER"
    })
    void classifiesSpecExamples(String series, String home, String away, MatchFormat format,
                                MatchCategory expected) {
        assertThat(MatchCategoryClassifier.classify(MatchSource.CRICKETDATA, format, series, home, away))
                .isEqualTo(expected);
    }

    @Test
    void simulatedMatchBetweenTwoCountriesIsOther() {
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.SIMULATED, MatchFormat.T20, "ICC World Cup", "India", "Australia"))
                .isEqualTo(MatchCategory.OTHER);
    }

    @Test
    void supportsCountryAliasesAndTrailingSuffixes() {
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.T20, null, "USA", "UAE"))
                .isEqualTo(MatchCategory.INTERNATIONAL);
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.ODI, null, "United States of America", "PNG"))
                .isEqualTo(MatchCategory.INTERNATIONAL);
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.TEST, null, "India A", "England Under-19s"))
                .isEqualTo(MatchCategory.INTERNATIONAL);
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.T20, null, "West Indies Under 19", "Papua New Guinea"))
                .isEqualTo(MatchCategory.INTERNATIONAL);
    }

    @Test
    void recognizesWomenSeriesAndShortSuffix() {
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.T20, "WPL 2026", "Mumbai", "Delhi"))
                .isEqualTo(MatchCategory.WOMEN);
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.T20, "WBBL 2026", "Sixers", "Heat"))
                .isEqualTo(MatchCategory.WOMEN);
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.T20, "WCPL 2026", "Trinbago", "Guyana"))
                .isEqualTo(MatchCategory.WOMEN);
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.T20, null, "Thailand W", "Indonesia W"))
                .isEqualTo(MatchCategory.WOMEN);
    }

    @Test
    void usesWholeWordMatchingOnly() {
        // "ipl" inside "triple" must not match IPL
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.T20, "Triple Header Cup", "Alpha XI", "Beta XI"))
                .isEqualTo(MatchCategory.OTHER);
        // "sa" / "csa" inside another word must not match
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.T20, "CSAT Invitational", "Alpha XI", "Beta XI"))
                .isEqualTo(MatchCategory.OTHER);
        // Case & extra whitespace tolerance
        assertThat(MatchCategoryClassifier.classify(
                MatchSource.CRICKETDATA, MatchFormat.T20, "  indian   premier  league  ", "Mumbai", "Chennai"))
                .isEqualTo(MatchCategory.LEAGUES);
    }
}
