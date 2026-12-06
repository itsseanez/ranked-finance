package com.rankedfinance.categories;

import java.util.Locale;
import java.util.UUID;

/** A merchant-key pattern that picks a category. {@code userIdOrNull} is null for starter rules. */
public record CategoryRule(
        UUID id, UUID userIdOrNull, String pattern, Match match, UUID categoryId, int priority) {

    public enum Match {
        CONTAINS,
        EXACT;

        public String dbValue() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Match fromDb(String value) {
            return valueOf(value.toUpperCase(Locale.ROOT));
        }
    }
}
