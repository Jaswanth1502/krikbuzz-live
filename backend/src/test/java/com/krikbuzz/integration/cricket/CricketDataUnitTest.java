package com.krikbuzz.integration.cricket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.match.MatchFormat;
import com.krikbuzz.match.MatchStatus;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class CricketDataUnitTest {

    private final CricketDataNormalizer normalizer = new CricketDataNormalizer();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void mapsMatchTypes() {
        assertThat(CricketDataNormalizer.format("t20")).isEqualTo(MatchFormat.T20);
        assertThat(CricketDataNormalizer.format("ODI")).isEqualTo(MatchFormat.ODI);
        assertThat(CricketDataNormalizer.format("test")).isEqualTo(MatchFormat.TEST);
        assertThat(CricketDataNormalizer.format("t10")).isEqualTo(MatchFormat.CUSTOM);
        assertThat(CricketDataNormalizer.format(null)).isEqualTo(MatchFormat.CUSTOM);
    }

    @Test
    void parsesGmtTimes() {
        assertThat(CricketDataNormalizer.gmt("2026-12-21T14:00:00")).isEqualTo(Instant.parse("2026-12-21T14:00:00Z"));
        assertThat(CricketDataNormalizer.gmt("garbage")).isNull();
    }

    @Test
    void missingFieldsStayNullInsteadOfBeingGuessed() throws Exception {
        ProviderMatch m = normalizer.normalize(mapper.readTree("{\"id\":\"x1\",\"teams\":[\"A\",\"B\"]}"));
        assertThat(m.started()).isNull();
        assertThat(m.ended()).isNull();
        assertThat(m.venue()).isNull();
        assertThat(m.scores()).isEmpty();
        assertThatThrownBy(() -> normalizer.normalize(mapper.readTree("{\"name\":\"no id\"}")))
                .isInstanceOf(CricketDataException.class);
    }

    @Test
    void parsesTossAndWinnerCaseInsensitively() throws Exception {
        ProviderMatch m = normalizer.normalize(mapper.readTree(
                "{\"id\":\"x\",\"teams\":[\"Karnataka\",\"Kerala\"],\"tossWinner\":\"kerala\",\"tossChoice\":\"bat\",\"matchWinner\":\"Karnataka\"}"));
        assertThat(m.tossWinner()).isEqualTo("kerala");
        var home = new com.krikbuzz.team.Team();
        home.setName("Karnataka");
        var away = new com.krikbuzz.team.Team();
        away.setName("Kerala");
        assertThat(ProviderMatchImporter.teamNamed(m.tossWinner(), home, away)).isSameAs(away);
        assertThat(ProviderMatchImporter.teamNamed("Someone Else", home, away)).isNull();
        assertThat(ProviderMatchImporter.tossDecision("bat")).isEqualTo(com.krikbuzz.match.TossDecision.BAT);
        assertThat(ProviderMatchImporter.tossDecision("Field")).isEqualTo(com.krikbuzz.match.TossDecision.BOWL);
        assertThat(ProviderMatchImporter.tossDecision("unknown")).isNull();
    }

    @Test
    void convertsOversNotationToBalls() {
        assertThat(new ProviderMatch.InningsScore("i", 0, 0, "19.4").legalBalls()).isEqualTo(118);
        assertThat(new ProviderMatch.InningsScore("i", 0, 0, "20").legalBalls()).isEqualTo(120);
        assertThat(new ProviderMatch.InningsScore("i", 0, 0, null).legalBalls()).isZero();
        assertThatThrownBy(() -> new ProviderMatch.InningsScore("i", 0, 0, "3.7").legalBalls())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void statusMovesOnlyOnProviderEvidence() {
        ProviderMatch unknown = new ProviderMatch("CRICKETDATA", "x", null, MatchFormat.T20, null, null, null,
                List.of("A", "B"), List.of(), null, null);
        assertThat(ProviderMatchImporter.status(unknown, MatchStatus.SCHEDULED)).isEqualTo(MatchStatus.SCHEDULED);
        ProviderMatch scoring = new ProviderMatch("CRICKETDATA", "x", null, MatchFormat.T20, null, null, null,
                List.of("A", "B"), List.of(new ProviderMatch.InningsScore("A Inning 1", 10, 0, "1")), null, null);
        assertThat(ProviderMatchImporter.status(scoring, MatchStatus.SCHEDULED)).isEqualTo(MatchStatus.LIVE);
        ProviderMatch ended = new ProviderMatch("CRICKETDATA", "x", null, MatchFormat.T20, null, null, null,
                List.of("A", "B"), List.of(), true, true);
        assertThat(ProviderMatchImporter.status(ended, MatchStatus.LIVE)).isEqualTo(MatchStatus.COMPLETED);
    }

    @Test
    void derivesShortNames() {
        assertThat(ProviderMatchImporter.shortName("Royal Challengers Bengaluru")).isEqualTo("RCB");
        assertThat(ProviderMatchImporter.shortName("India")).isEqualTo("IND");
        assertThat(ProviderMatchImporter.shortName("A")).isEqualTo("AX");
    }

    @Test
    void refusesToCallWithoutKey() {
        CricketDataProperties props = new CricketDataProperties("http://127.0.0.1:1/v1", "", Duration.ofSeconds(1),
                Duration.ofSeconds(1), 0, Duration.ZERO, 100, 10, Duration.ofMinutes(1), Duration.ofMinutes(1), false);
        ApiUsageService usage = mock(ApiUsageService.class);
        CricketDataClient client = new CricketDataClient(props, usage, mapper, RestClient.builder());
        assertThatThrownBy(() -> client.get("currentMatches", Map.of(), 100))
                .isInstanceOfSatisfying(CricketDataException.class,
                        e -> assertThat(e.kind()).isEqualTo(CricketDataException.Kind.NOT_CONFIGURED));
        verifyNoInteractions(usage);
    }
}
