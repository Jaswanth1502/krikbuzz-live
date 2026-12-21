package com.krikbuzz.match;

/** Format rules for limited-overs configuration. Pure functions, unit tested. */
public final class MatchRules {

    private MatchRules() {
    }

    /**
     * Resolves overs per innings for a format. T20 and ODI have fixed lengths, TEST is unlimited (null),
     * CUSTOM must state 1–50 overs.
     *
     * @throws IllegalArgumentException with a user-facing message when the combination is invalid
     */
    public static Integer resolveOvers(MatchFormat format, Integer requested) {
        return switch (format) {
            case T20 -> fixed(format, 20, requested);
            case ODI -> fixed(format, 50, requested);
            case TEST -> {
                if (requested != null) throw new InvalidMatchException("TEST matches have no overs limit");
                yield null;
            }
            case CUSTOM -> {
                if (requested == null || requested < 1 || requested > 50) {
                    throw new InvalidMatchException("CUSTOM matches need oversPerInnings between 1 and 50");
                }
                yield requested;
            }
        };
    }

    private static int fixed(MatchFormat format, int overs, Integer requested) {
        if (requested != null && requested != overs) {
            throw new InvalidMatchException(format + " matches are " + overs + " overs per innings");
        }
        return overs;
    }
}
