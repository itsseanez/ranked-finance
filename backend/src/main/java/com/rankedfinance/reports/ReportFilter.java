package com.rankedfinance.reports;

import java.util.Set;
import java.util.UUID;

/** Optional filters for every report section; an empty set means "no filter on that". */
public record ReportFilter(
        Set<UUID> accountIds, Set<String> categoryKeys, Set<String> merchantKeys) {

    public ReportFilter {
        accountIds = accountIds == null ? Set.of() : Set.copyOf(accountIds);
        categoryKeys = categoryKeys == null ? Set.of() : Set.copyOf(categoryKeys);
        merchantKeys = merchantKeys == null ? Set.of() : Set.copyOf(merchantKeys);
    }

    /** The precomputed month x category totals can answer when no account or merchant is set. */
    public boolean readsMonthlyTotals() {
        return accountIds.isEmpty() && merchantKeys.isEmpty();
    }

    public boolean isEmpty() {
        return accountIds.isEmpty() && categoryKeys.isEmpty() && merchantKeys.isEmpty();
    }
}
