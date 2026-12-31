package com.rankedfinance.reports;

import java.util.Set;
import java.util.UUID;

/**
 * Optional filters for every report section; an empty set means "no filter on that". {@code
 * ownerId} is null for the household view (shared accounts only) and the viewer's id for Just me
 * (only the accounts they own, private ones included). {@code tagIds} keeps transactions with any
 * of those tags, {@code untagged} those with none; both together keep either.
 */
public record ReportFilter(
        Set<UUID> accountIds,
        Set<String> categoryKeys,
        Set<String> merchantKeys,
        UUID ownerId,
        Set<UUID> tagIds,
        boolean untagged) {

    public ReportFilter {
        accountIds = accountIds == null ? Set.of() : Set.copyOf(accountIds);
        categoryKeys = categoryKeys == null ? Set.of() : Set.copyOf(categoryKeys);
        merchantKeys = merchantKeys == null ? Set.of() : Set.copyOf(merchantKeys);
        tagIds = tagIds == null ? Set.of() : Set.copyOf(tagIds);
    }

    /** A filter without tags. */
    public ReportFilter(
            Set<UUID> accountIds,
            Set<String> categoryKeys,
            Set<String> merchantKeys,
            UUID ownerId) {
        this(accountIds, categoryKeys, merchantKeys, ownerId, null, false);
    }

    /** A household-view filter. */
    public ReportFilter(Set<UUID> accountIds, Set<String> categoryKeys, Set<String> merchantKeys) {
        this(accountIds, categoryKeys, merchantKeys, null);
    }

    /** One tag's transactions, for the tag page. */
    static ReportFilter ofTag(UUID tagId, UUID ownerId) {
        return new ReportFilter(null, null, null, ownerId, Set.of(tagId), false);
    }

    /** True for Just me: the rows of the accounts {@link #ownerId} owns. */
    public boolean justMe() {
        return ownerId != null;
    }

    public boolean byTag() {
        return !tagIds.isEmpty() || untagged;
    }

    /**
     * The precomputed month x category totals can answer when no account, merchant, or tag is set,
     * in the household view only: {@code monthly_totals} holds the shared accounts' totals.
     */
    public boolean readsMonthlyTotals() {
        return !justMe() && accountIds.isEmpty() && merchantKeys.isEmpty() && !byTag();
    }

    public boolean isEmpty() {
        return accountIds.isEmpty() && categoryKeys.isEmpty() && merchantKeys.isEmpty() && !byTag();
    }
}
