package com.rankedfinance.accounts;

import jakarta.validation.constraints.NotNull;

/** {@code "shared"} or {@code "private"}. */
public record VisibilityRequest(@NotNull String visibility) {}
