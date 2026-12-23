package com.rankedfinance.reports;

import com.rankedfinance.errors.ApiException;

/**
 * Whose money a report counts: {@code household} (the default) is the household's shared accounts;
 * {@code me} is the accounts the viewer owns, their private ones included.
 */
public enum ReportScope {
    HOUSEHOLD("household"),
    ME("me");

    private final String value;

    ReportScope(String value) {
        this.value = value;
    }

    /** The value in a query string and in a saved report's setup. */
    public String value() {
        return value;
    }

    /** Blank means household; anything other than the two values is a 400 on {@code scope}. */
    public static ReportScope parse(String text) {
        if (text == null || text.isBlank()) {
            return HOUSEHOLD;
        }
        for (ReportScope scope : values()) {
            if (scope.value.equals(text.strip())) {
                return scope;
            }
        }
        throw ApiException.invalidField("scope", "Pick household or me.");
    }
}
