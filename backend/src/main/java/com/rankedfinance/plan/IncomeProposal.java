package com.rankedfinance.plan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Deposits that look like an income source, for a person to confirm or dismiss. It counts for
 * nothing until then.
 *
 * @param matchKey names the pattern when dismissing it: {@code <account id>:<merchant key>}
 * @param merchantKey what a source made from it stores as its {@code matchMerchantKey}
 * @param depositCount paydays, with one day's deposits counted together
 */
public record IncomeProposal(
        String matchKey,
        String merchantKey,
        String suggestedName,
        UUID accountId,
        String accountName,
        IncomeType type,
        PaySchedule schedule,
        BigDecimal suggestedPlannedAmount,
        BigDecimal averageAmount,
        BigDecimal rangeLow,
        BigDecimal rangeHigh,
        int depositCount,
        LocalDate lastDepositDate) {}
