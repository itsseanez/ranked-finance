package com.rankedfinance.accounts;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** currency is optional; when given it must be the install's home currency. */
public record CreateManualAccountRequest(
        @NotBlank String name,
        String institutionName,
        String mask,
        @NotNull String kind,
        @NotNull String balance,
        String apr,
        String minimumPayment,
        String updateReminder,
        String currency) {}
