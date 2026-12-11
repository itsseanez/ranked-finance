package com.rankedfinance.ranks;

import java.util.Locale;

/**
 * What one day says about one rank: its own numbers pass, they fail, or they can't be trusted today
 * (a stale link, or history that isn't there yet).
 */
public enum Outcome {
    MET,
    FAILED,
    UNVERIFIED;

    /** The lowercase form stored in jsonb, such as {@code unverified}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The outcome for a stored key; throws on anything else. */
    public static Outcome of(String key) {
        return valueOf(key.toUpperCase(Locale.ROOT));
    }
}
