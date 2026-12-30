package com.rankedfinance.accounts;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Published inside the transaction that deleted an account permanently, so listeners can rebuild
 * what was worked out from it (the monthly totals, then the ranks) before it commits.
 *
 * @param months the months the deleted account had transactions in
 * @param rankedFrom the day the account was added, in the household's time zone, which is the first
 *     day a rank could have counted it; empty for a private account, which counts toward no rank
 */
public record AccountDeleted(
        UUID householdId, Set<YearMonth> months, Optional<LocalDate> rankedFrom) {}
