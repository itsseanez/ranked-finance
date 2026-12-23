package com.rankedfinance.categories;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** Two transactions to pair by hand as one transfer: the money out and the money in. */
public record TransferPairRequest(@NotNull UUID outTransactionId, @NotNull UUID inTransactionId) {}
