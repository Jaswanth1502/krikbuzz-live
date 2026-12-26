package com.krikbuzz.integration.cricket;

import java.time.LocalDate;
import java.time.MonthDay;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure helper for filtering and prioritizing CricketData series around the current window.
 * Handles incomplete dates (e.g. "Dec 27" without a year, or null startDate) safely without throwing.
 */
public final class SeriesSelector {

    public static final Set<String> BIG_TEAMS = Set.of(
            "australia", "england", "south africa", "new zealand",
            "pakistan", "west indies", "sri lanka", "bangladesh", "afghanistan"
    );

    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
    private static final DateTimeFormatter MONTH_DAY_YEAR = DateTimeFormatter.ofPattern("MMM d yyyy", Locale.ENGLISH);

    private static final Pattern NON_SENIOR_OR_NON_INTL = Pattern.compile(
            "\\b(?:u19|under[- ]19s?|lions|softball|legends|masters|challenger|emergings?|emerging|a team|india a|" +
                    "australia a|england a|south africa a|new zealand a|pakistan a|sri lanka a|west indies a|" +
                    "bangladesh a|afghanistan a|zimbabwe a|ireland a|premier league|ipl|wpl|wbbl|wcpl|sa20|bpl|" +
                    "psl|cpl|bbl|ilt20|lpl|npl|mlc|the hundred|postponed)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern LEAGUE_SERIES = Pattern.compile(
            "\\b(?:indian premier league|ipl|big bash league|big bash|bbl|wbbl|pakistan super league|psl|sa20|" +
                    "caribbean premier league|cpl|wcpl|bangladesh premier league|bpl|international league t20|ilt20|" +
                    "the hundred|major league cricket|mlc|lanka premier league|lpl|nepal premier league|npl|wpl)\\b",
            Pattern.CASE_INSENSITIVE);

    private SeriesSelector() {
    }

    public record SeriesSummary(String id, String name, String startDateRaw, String endDateRaw,
                                LocalDate startDate, LocalDate endDate) {
    }

    public static SeriesSummary summary(String id, String name, String startRaw, String endRaw, LocalDate today) {
        LocalDate start = parseDate(startRaw, null, today.getYear());
        LocalDate end = parseDate(endRaw, start, today.getYear());
        if (start != null && end != null && end.isBefore(start)) {
            // Year wrap: e.g. start "2026-12-12", end "Jan 26" -> 2027-01-26
            end = end.plusYears(1);
        }
        // If startDate was missing but endDate exists, infer start near endDate if needed
        return new SeriesSummary(id, name, startRaw, endRaw, start, end);
    }

    /**
     * Parses ISO dates ("2026-12-27"), month-day strings ("Dec 27", "Jan 09"), or "MMM d yyyy".
     * Returns null when missing or unparseable instead of throwing.
     */
    public static LocalDate parseDate(String raw, LocalDate referenceStart, int fallbackYear) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim().replaceAll("\\s+", " ");
        try {
            return LocalDate.parse(s, ISO_DATE);
        } catch (DateTimeParseException ignored) { }
        try {
            return LocalDate.parse(s, MONTH_DAY_YEAR);
        } catch (DateTimeParseException ignored) { }
        try {
            MonthDay md = MonthDay.parse(s, MONTH_DAY);
            int year = referenceStart != null ? referenceStart.getYear() : fallbackYear;
            // Handle Feb 29 safely
            try {
                return md.atYear(year);
            } catch (Exception e) {
                return md.atYear(year + 1);
            }
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    public static boolean overlapsWindow(SeriesSummary s, LocalDate windowStart, LocalDate windowEnd) {
        if (s.startDate() == null && s.endDate() == null) return false;
        LocalDate effStart = s.startDate() != null ? s.startDate() : s.endDate();
        LocalDate effEnd = s.endDate() != null ? s.endDate() : s.startDate();
        return !effEnd.isBefore(windowStart) && !effStart.isAfter(windowEnd);
    }

    /**
     * Priority:
     * 1 = Senior India men's or women's international series
     * 2 = Series between two of the 9 big teams (men or women)
     * 3 = T20 leagues (BBL, SA20, BPL, ILT20, IPL, WPL, WBBL, etc.)
     * 4 = Everything else
     */
    public static int priority(String name) {
        if (name == null || name.isBlank()) return 4;
        String lower = name.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        boolean hasLeague = LEAGUE_SERIES.matcher(lower).find();
        boolean nonSenior = NON_SENIOR_OR_NON_INTL.matcher(lower).find();

        if (!nonSenior && containsWord(lower, "india")) {
            return 1;
        }
        if (!nonSenior && countBigTeams(lower) >= 2) {
            return 2;
        }
        if (hasLeague) {
            return 3;
        }
        return 4;
    }

    public static List<SeriesSummary> selectTop(List<SeriesSummary> candidates, LocalDate today, int maxCount) {
        LocalDate windowStart = today.minusDays(7);
        LocalDate windowEnd = today.plusDays(14);
        Map<String, SeriesSummary> unique = new LinkedHashMap<>();
        for (SeriesSummary s : candidates) {
            if (s.id() != null && !s.id().isBlank() && overlapsWindow(s, windowStart, windowEnd)) {
                unique.putIfAbsent(s.id(), s);
            }
        }
        return unique.values().stream()
                .sorted(Comparator
                        .comparingInt((SeriesSummary s) -> priority(s.name()))
                        .thenComparing(s -> s.startDate() != null ? s.startDate() : s.endDate(),
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SeriesSummary::name, Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(Math.max(0, maxCount))
                .toList();
    }

    private static int countBigTeams(String lowerName) {
        int count = 0;
        for (String team : BIG_TEAMS) {
            if (containsWord(lowerName, team)) {
                count++;
            }
        }
        return count;
    }

    private static boolean containsWord(String text, String phrase) {
        return Pattern.compile("(?<![\\p{Alnum}])" + Pattern.quote(phrase) + "(?![\\p{Alnum}])",
                Pattern.CASE_INSENSITIVE).matcher(text).find();
    }
}
