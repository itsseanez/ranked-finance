package com.rankedfinance.categories;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Purchases that match a search, newest first. Money is a decimal string (ADR 0017). merchantKey
 * and merchantName are set when every hit is one merchant, or when one hit's merchant name equals
 * the search text (ignoring case); the web app links them to Reports. Both are null otherwise.
 */
public record TransactionSearchResult(
        List<TransactionHit> hits, String merchantKey, String merchantName) {

    /**
     * accountMask and categoryName are null when the account has no mask or the row no category.
     */
    public record TransactionHit(
            UUID id,
            UUID accountId,
            String accountName,
            String accountMask,
            LocalDate date,
            String merchantName,
            String description,
            String categoryName,
            String amount,
            String currency,
            boolean pending) {}

    static TransactionSearchResult empty() {
        return new TransactionSearchResult(List.of(), null, null);
    }
}
