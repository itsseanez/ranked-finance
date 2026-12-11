package com.rankedfinance.sync;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One transaction as a provider reports it, already normalized. A null merchantLogoUrl means the
 * provider has no logo for it. A null currency means the provider didn't say; it is stored in its
 * account's currency.
 */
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
        String providerCategory,
        String merchantLogoUrl) {}
