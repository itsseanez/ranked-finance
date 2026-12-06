package com.rankedfinance.sync;

import java.time.YearMonth;
import java.util.Set;
import java.util.UUID;

/**
 * Published inside the transaction that changed a user's transactions, so listeners can update what
 * depends on them (categories, transfer suggestions, monthly totals) before it commits.
 *
 * @param transactionIds the rows added or modified; removed rows are gone and aren't listed
 * @param months the months of every added, modified, and removed row
 */
public record TransactionsChanged(UUID userId, Set<UUID> transactionIds, Set<YearMonth> months) {

    public TransactionsChanged {
        transactionIds = Set.copyOf(transactionIds);
        months = Set.copyOf(months);
    }
}
