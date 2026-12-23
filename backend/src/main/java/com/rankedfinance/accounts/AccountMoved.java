package com.rankedfinance.accounts;

import java.time.YearMonth;
import java.util.Set;
import java.util.UUID;

/**
 * Published inside the transaction that moved an account to another household, so listeners can
 * rebuild both households' totals for the months its transactions are in before it commits.
 *
 * @param months the months the account has transactions in
 */
public record AccountMoved(UUID fromHouseholdId, UUID toHouseholdId, Set<YearMonth> months) {}
