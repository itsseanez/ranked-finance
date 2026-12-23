package com.rankedfinance.sync;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * What Plaid Link hands the frontend on success: the one-time public token, the institution, and
 * the accounts the user picked (used only to catch a duplicate login before the exchange).
 * visibility is what the new accounts get: "shared" (the default when absent) or "private" ("Keep
 * this account private"); later syncs give it to any account added from this bank.
 */
public record ExchangeRequest(
        @NotBlank String publicToken,
        @NotBlank String institutionId,
        @Size(max = 100) List<LinkAccount> accounts,
        String visibility) {

    // The public token can be exchanged for an access token until it expires; keep it out of logs.
    @Override
    public String toString() {
        return "ExchangeRequest[publicToken=redacted, institutionId=" + institutionId + "]";
    }
}
