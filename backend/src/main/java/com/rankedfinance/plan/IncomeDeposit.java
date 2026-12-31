package com.rankedfinance.plan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One deposit counted as earned income, for {@link IncomeDetector}. {@code merchant} and {@code
 * merchantKey} are null when the bank named none and the row was never categorized.
 */
public record IncomeDeposit(
        UUID accountId,
        String accountName,
        LocalDate date,
        BigDecimal amount,
        String merchant,
        String description,
        String merchantKey) {}
