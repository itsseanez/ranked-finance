package com.rankedfinance.accounts;

import java.time.YearMonth;
import java.util.Set;
import java.util.UUID;

/**
 * Published inside the transaction that deleted an account permanently, so listeners can rebuild
 * what was worked out from its transactions (the monthly totals) before it commits.
 *
 * @param months the months the deleted account had transactions in
 */
public record AccountDeleted(UUID householdId, Set<YearMonth> months) {}
