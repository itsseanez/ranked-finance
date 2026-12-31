package com.rankedfinance.plan;

import java.time.LocalDate;
import java.util.UUID;

/** Deposits that look like an income source. See {@link IncomeProposal}. */
public record IncomeProposalView(
        String matchKey,
        String merchantKey,
        String suggestedName,
        UUID accountId,
        String accountName,
        String type,
        String schedule,
        String suggestedPlannedAmount,
        String averageAmount,
        String rangeLow,
        String rangeHigh,
        int depositCount,
        LocalDate lastDepositDate) {}
