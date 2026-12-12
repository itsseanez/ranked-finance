package com.rankedfinance.plan;

import java.util.Locale;

/** What the user chose to do with a low-rate loan: pay it off, or build cash to cover it. */
public enum LoanRoute {
    PAY_OFF,
    BUILD_COVER;

    /** The lower-case wire value, such as {@code build_cover}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static LoanRoute of(String key) {
        return valueOf(key.toUpperCase(Locale.ROOT));
    }
}
