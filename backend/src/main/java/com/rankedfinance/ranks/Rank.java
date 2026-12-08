package com.rankedfinance.ranks;

import java.util.Locale;
import java.util.Optional;

/** The ladder, lowest first. Ranks stack: a rank counts only if every rank below it is met. */
public enum Rank {
    IRON,
    BRONZE,
    SILVER,
    GOLD,
    PLATINUM,
    DIAMOND,
    MASTER,
    GRANDMASTER,
    LEGEND;

    /** The lower-case key used in the database and the API, such as {@code gold}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Rank of(String key) {
        return valueOf(key.toUpperCase(Locale.ROOT));
    }

    public Optional<Rank> below() {
        return ordinal() == 0 ? Optional.empty() : Optional.of(values()[ordinal() - 1]);
    }
}
