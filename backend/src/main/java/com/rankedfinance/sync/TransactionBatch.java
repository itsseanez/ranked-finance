package com.rankedfinance.sync;

import java.util.List;

/** One complete sync run: every change since the starting cursor, and the cursor to save. */
public record TransactionBatch(
        List<ProviderTransaction> added,
        List<ProviderTransaction> modified,
        List<String> removedIds,
        String nextCursor) {}
