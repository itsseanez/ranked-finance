package com.rankedfinance.sync;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One transaction as a provider reports it, already normalized. */
public record ProviderTransaction(
        String providerTransactionId,
        String providerAccountId,
        LocalDate date,
        LocalDate authorizedDate,
        BigDecimal amount,
        String currency,
        boolean pending,
        String replacesPendingId,
        String description,
        String merchant,
        String providerCategory) {}
