package com.rankedfinance.accounts;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** kind is property or other_asset. A property with an address and no value is looked up. */
public record CreateAssetRequest(
        @NotNull String kind,
        @NotBlank String name,
        String address,
        String value,
        UUID linkedLoanId) {}
