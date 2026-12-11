package com.rankedfinance.categories;

import java.time.LocalDate;
import java.util.UUID;

/**
 * A transaction as the review screens show it. Money is a decimal string (ADR 0017). categoryKey
 * and categorySource are null for a row that was never categorized; merchantLogoId and
 * merchantLogoColor are null when the merchant has no stored image.
 */
public record TransactionRow(
        UUID id,
        UUID accountId,
        String accountName,
        LocalDate date,
        String amount,
        String currency,
        String description,
        String merchant,
        String merchantKey,
        String categoryKey,
        CategorySource categorySource,
        boolean pending,
        UUID merchantLogoId,
        String merchantLogoColor) {}
