package com.rankedfinance.accounts;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * currency is optional; when given it must be the install's home currency. debtType (card,
 * mortgage, auto, student, other) is required for a debt and not allowed for any other kind.
 * visibility is "shared" (the default when absent) or "private" ("Keep this account private").
 */
public record CreateManualAccountRequest(
        @NotBlank String name,
        String institutionName,
        String mask,
        @NotNull String kind,
        @NotNull String balance,
        String apr,
        String minimumPayment,
        String updateReminder,
        String currency,
        String debtType,
        String visibility) {

    /** A request with no visibility, which makes a shared account. */
    public CreateManualAccountRequest(
            String name,
            String institutionName,
            String mask,
            String kind,
            String balance,
            String apr,
            String minimumPayment,
            String updateReminder,
            String currency,
            String debtType) {
        this(
                name,
                institutionName,
                mask,
                kind,
                balance,
                apr,
                minimumPayment,
                updateReminder,
                currency,
                debtType,
                null);
    }
}
