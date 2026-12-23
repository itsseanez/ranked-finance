package com.rankedfinance.categories;

import java.util.Locale;
import java.util.UUID;

/**
 * A merchant-key pattern that picks a category. {@code householdIdOrNull} is null for starter
 * rules, which belong to the install; a household's rules apply to all of its accounts.
 */
public record CategoryRule(
        UUID id,
        UUID householdIdOrNull,
        String pattern,
        Match match,
        UUID categoryId,
        int priority) {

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
