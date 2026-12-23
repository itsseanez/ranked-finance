package com.rankedfinance.reports;

import java.util.Set;
import java.util.UUID;

/**
 * Optional filters for every report section; an empty set means "no filter on that". {@code
 * ownerId} is null for the household view (shared accounts only) and the viewer's id for Just me
 * (only the accounts they own, private ones included).
 */
public record ReportFilter(
        Set<UUID> accountIds, Set<String> categoryKeys, Set<String> merchantKeys, UUID ownerId) {

    public ReportFilter {
        accountIds = accountIds == null ? Set.of() : Set.copyOf(accountIds);
        categoryKeys = categoryKeys == null ? Set.of() : Set.copyOf(categoryKeys);
        merchantKeys = merchantKeys == null ? Set.of() : Set.copyOf(merchantKeys);
    }

    /** A household-view filter. */
    public ReportFilter(Set<UUID> accountIds, Set<String> categoryKeys, Set<String> merchantKeys) {
        this(accountIds, categoryKeys, merchantKeys, null);
    }

    /** True for Just me: the rows of the accounts {@link #ownerId} owns. */
    public boolean justMe() {
        return ownerId != null;
    }

    /**
     * The precomputed month x category totals can answer when no account or merchant is set, in the
     * household view only: {@code monthly_totals} holds the shared accounts' totals.
     */
    public boolean readsMonthlyTotals() {
        return !justMe() && accountIds.isEmpty() && merchantKeys.isEmpty();
    }

    public boolean isEmpty() {
        return accountIds.isEmpty() && categoryKeys.isEmpty() && merchantKeys.isEmpty();
    }
}
