package com.rankedfinance.categories;

import java.util.Locale;

/** Where a transaction's category came from, stored lowercase (for example {@code user_rule}). */
public enum CategorySource {
    USER,
    USER_RULE,
    STARTER_RULE,
    PROVIDER,
    AI,
    NONE;

    public String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static CategorySource fromDb(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }
}
