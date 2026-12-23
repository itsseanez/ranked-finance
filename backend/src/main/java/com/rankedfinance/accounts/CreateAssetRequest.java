package com.rankedfinance.accounts;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * kind is property or other_asset. A property with an address and no value is looked up. visibility
 * is "shared" (the default when absent) or "private".
 */
public record CreateAssetRequest(
        @NotNull String kind,
        @NotBlank String name,
        String address,
        String value,
        UUID linkedLoanId,
        String visibility) {

    /** A request with no visibility, which makes a shared asset. */
    public CreateAssetRequest(
            String kind, String name, String address, String value, UUID linkedLoanId) {
        this(kind, name, address, value, linkedLoanId, null);
    }
}
