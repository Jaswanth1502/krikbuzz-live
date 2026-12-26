package com.krikbuzz.match;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure, deterministic classifier that assigns a {@link MatchCategory} from match metadata.
 * No database or network access. All comparisons are case-insensitive, whitespace-normalized,
 * and use whole-word / whole-phrase matching.
 */
public final class MatchCategoryClassifier {

    /**
     * ICC full and associate members plus common spellings. Intentionally excludes single Caribbean islands
     * (e.g. Barbados, Jamaica) which compete under West Indies internationally.
     */
    public static final Set<String> ICC_COUNTRIES = Set.of(
            // Full members
            "afghanistan",
            "australia",
            "bangladesh",
            "england",
            "india",
            "ireland",
            "new zealand",
            "pakistan",
            "south africa",
            "sri lanka",
            "west indies",
            "zimbabwe",
            // Associate members & common spellings
            "argentina",
            "austria",
            "bahrain",
            "belgium",
            "belize",
            "bermuda",
            "bhutan",
            "botswana",
            "brazil",
            "bulgaria",
            "cambodia",
            "cameroon",
            "canada",
            "cayman islands",
            "chile",
            "china",
            "cook islands",
            "costa rica",
            "croatia",
            "cyprus",
            "czech republic",
            "czechia",
            "denmark",
            "estonia",
            "eswatini",
            "fiji",
            "finland",
            "france",
            "gambia",
            "germany",
            "ghana",
            "gibraltar",
            "greece",
            "guernsey",
            "hong kong",
            "hungary",
            "indonesia",
            "iran",
            "isle of man",
            "israel",
            "italy",
            "ivory coast",
            "japan",
            "jersey",
            "kenya",
            "kuwait",
            "lesotho",
            "luxembourg",
            "malawi",
            "malaysia",
            "maldives",
            "mali",
            "malta",
            "mexico",
            "mongolia",
            "mozambique",
            "myanmar",
            "namibia",
            "nepal",
            "netherlands",
            "nigeria",
            "norway",
            "oman",
            "panama",
            "papua new guinea",
            "png",
            "peru",
            "philippines",
            "portugal",
            "qatar",
            "romania",
            "rwanda",
            "samoa",
            "saudi arabia",
            "scotland",
            "serbia",
            "seychelles",
            "sierra leone",
            "singapore",
            "slovenia",
            "south korea",
            "spain",
            "st helena",
            "suriname",
            "sweden",
            "switzerland",
            "tanzania",
            "thailand",
            "timor-leste",
            "turkey",
            "turkiye",
            "uganda",
            "uae",
            "united arab emirates",
            "usa",
            "united states",
            "united states of america",
            "uzbekistan",
            "vanuatu",
            "zambia"
    );

    public static final List<String> WOMEN_SERIES_KEYWORDS = List.of(
            "women", "womens", "women's", "wpl", "wbbl", "wcpl"
    );

    public static final List<String> WOMEN_TEAM_KEYWORDS = List.of(
            "women", "womens", "women's"
    );

    public static final List<String> LEAGUE_KEYWORDS = List.of(
            "indian premier league", "ipl",
            "big bash league", "bbl",
            "pakistan super league", "psl",
            "sa20",
            "caribbean premier league", "cpl",
            "bangladesh premier league", "bpl",
            "international league t20", "ilt20",
            "the hundred",
            "major league cricket", "mlc",
            "lanka premier league", "lpl",
            "nepal premier league", "npl"
    );

    public static final List<String> DOMESTIC_KEYWORDS = List.of(
            "ranji trophy",
            "vijay hazare",
            "syed mushtaq ali",
            "duleep trophy",
            "irani cup",
            "deodhar trophy",
            "cooch behar",
            "sheffield shield",
            "one-day cup",
            "county championship",
            "vitality blast",
            "t20 blast",
            "plunket shield",
            "ford trophy",
            "super smash",
            "quaid-e-azam trophy",
            "csa",
            "dhaka premier",
            "national cricket league",
            "super50"
    );

    private static final Pattern TRAILING_TEAM_SUFFIX = Pattern.compile(
            "\\s+(?:under-19s|under-19|under 19|u19|a)$", Pattern.CASE_INSENSITIVE);

    private static final Pattern WOMEN_SERIES_PATTERN = phrasePattern(WOMEN_SERIES_KEYWORDS);
    private static final Pattern WOMEN_TEAM_PATTERN = phrasePattern(WOMEN_TEAM_KEYWORDS);
    private static final Pattern LEAGUE_PATTERN = phrasePattern(LEAGUE_KEYWORDS);
    private static final Pattern DOMESTIC_PATTERN = phrasePattern(DOMESTIC_KEYWORDS);

    private MatchCategoryClassifier() {
    }

    public static MatchCategory classify(MatchSource source, MatchFormat format, String seriesName,
                                         String homeTeamName, String awayTeamName) {
        if (source == MatchSource.SIMULATED) {
            return MatchCategory.OTHER;
        }
        String series = normalize(seriesName);
        String home = normalize(homeTeamName);
        String away = normalize(awayTeamName);

        if (isWomen(series, home, away)) {
            return MatchCategory.WOMEN;
        }
        if (isCountry(home) && isCountry(away)) {
            return MatchCategory.INTERNATIONAL;
        }
        if (!series.isEmpty() && LEAGUE_PATTERN.matcher(series).find()) {
            return MatchCategory.LEAGUES;
        }
        if ((!series.isEmpty() && DOMESTIC_PATTERN.matcher(series).find())
                || format == MatchFormat.TEST || format == MatchFormat.ODI) {
            return MatchCategory.DOMESTIC;
        }
        return MatchCategory.OTHER;
    }

    private static boolean isWomen(String series, String home, String away) {
        if (!series.isEmpty() && WOMEN_SERIES_PATTERN.matcher(series).find()) return true;
        if (isWomenTeam(home) || isWomenTeam(away)) return true;
        return false;
    }

    private static boolean isWomenTeam(String team) {
        if (team.isEmpty()) return false;
        if (WOMEN_TEAM_PATTERN.matcher(team).find()) return true;
        return team.endsWith(" w");
    }

    static boolean isCountry(String normalizedTeam) {
        if (normalizedTeam.isEmpty()) return false;
        String base = TRAILING_TEAM_SUFFIX.matcher(normalizedTeam).replaceFirst("").trim();
        return ICC_COUNTRIES.contains(base);
    }

    private static String normalize(String value) {
        if (value == null) return "";
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static Pattern phrasePattern(List<String> phrases) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < phrases.size(); i++) {
            if (i > 0) sb.append('|');
            sb.append(Pattern.quote(phrases.get(i).toLowerCase(Locale.ROOT)));
        }
        // Whole word/phrase boundaries that also handle apostrophes and hyphens properly.
        return Pattern.compile("(?<![\\p{Alnum}])(?:" + sb + ")(?![\\p{Alnum}])", Pattern.CASE_INSENSITIVE);
    }
}
