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
     * openId is the row to open on the account's page: for a split purchase (which the page lists
     * as its lines) its newest line on that account, otherwise the same as id.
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
            boolean pending,
            UUID openId) {}

    static TransactionSearchResult empty() {
        return new TransactionSearchResult(List.of(), null, null);
    }
}
