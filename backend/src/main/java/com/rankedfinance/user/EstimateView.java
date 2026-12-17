package com.rankedfinance.user;

import java.util.Locale;
import java.util.Optional;

/**
 * Which growth rate projected dates assume: conservative, standard (the default), or generous. The
 * rates themselves are data in {@code ranks.json}; this is only the user's choice between them.
 */
public enum EstimateView {
    CONSERVATIVE,
    STANDARD,
    GENEROUS;

    /** The key the API and the database use, such as {@code "standard"}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The view for a key; empty for null or anything unknown, never an exception. */
    public static Optional<EstimateView> of(String key) {
        if (key == null) {
            return Optional.empty();
        }
        for (EstimateView view : values()) {
            if (view.key().equals(key)) {
                return Optional.of(view);
            }
        }
        return Optional.empty();
    }
}
