package com.rankedfinance.sync;

import java.util.List;

/** How {@link ConnectionSyncer#importAccounts} ended, with the accounts it left out. */
public record ImportResult(SyncOutcome outcome, List<SkippedAccount> skipped) {}
