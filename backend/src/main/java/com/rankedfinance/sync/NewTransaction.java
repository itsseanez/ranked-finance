package com.rankedfinance.sync;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A posted row to insert directly (demo data), with no provider behind it. {@code sourceId} is
 * stored as the provider transaction id, so it must be unique for the user.
 */
public record NewTransaction(
        UUID accountId,
        String sourceId,
        LocalDate date,
        BigDecimal amount,
        String currency,
        String description,
        String merchant) {}
