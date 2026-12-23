package com.rankedfinance.accounts;

import java.time.YearMonth;
import java.util.Set;
import java.util.UUID;

/**
 * Published inside the transaction that made an account private or shared it again, so listeners
 * can rebuild what household totals were worked out from its transactions (the monthly totals)
 * before it commits, as if it had always been that way.
 *
 * @param months the months the account has transactions in
 */
public record AccountVisibilityChanged(UUID householdId, Set<YearMonth> months) {}
