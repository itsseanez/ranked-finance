package com.rankedfinance.plan;

import java.util.Locale;

/** How debts are ordered when the plan lists what to pay off first. */
public enum PayoffOrder {
    HIGHEST_APR,
    SMALLEST_BALANCE;

    /** The lower-case wire value, such as {@code highest_apr}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static PayoffOrder of(String key) {
        return valueOf(key.toUpperCase(Locale.ROOT));
    }
}
