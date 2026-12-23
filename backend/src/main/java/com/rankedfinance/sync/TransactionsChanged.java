package com.rankedfinance.sync;

import java.time.YearMonth;
import java.util.Set;
import java.util.UUID;

/**
 * Published inside the transaction that changed a household's transactions, so listeners can update
 * what depends on them (categories, transfer suggestions, monthly totals) before it commits. It
 * names the household the rows belong to, which may not be the current household of whoever caused
 * the change.
 *
 * @param transactionIds the rows added or modified; removed rows are gone and aren't listed
 * @param months the months of every added, modified, and removed row
 */
public record TransactionsChanged(
        UUID householdId, Set<UUID> transactionIds, Set<YearMonth> months) {

    public TransactionsChanged {
        transactionIds = Set.copyOf(transactionIds);
        months = Set.copyOf(months);
    }
}
