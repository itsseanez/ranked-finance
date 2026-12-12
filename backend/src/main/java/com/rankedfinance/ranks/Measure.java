package com.rankedfinance.ranks;

import java.util.Locale;

/** How a rank rule reads its numbers: today's value, or a calendar, rolling, or average view. */
public enum Measure {
    CURRENT,
    CALENDAR_MONTH,
    ROLLING_RATIO,
    ROLLING_AVERAGE,
    AVERAGE_OF_MONTHS;

    /** Reads a stored key such as {@code calendar_month}; an unknown key throws. */
    public static Measure of(String key) {
        // valueOf looks an enum constant up by name, and throws IllegalArgumentException if absent.
        return valueOf(key.toUpperCase(Locale.ROOT));
    }
}
