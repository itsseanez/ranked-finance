package com.rankedfinance.plan;

import java.util.UUID;

/**
 * Create an income source. name, type, schedule, and plannedAmount are required; money is decimal
 * strings. See {@link IncomeSource.Details}.
 */
public record IncomeSourceRequest(
        String name,
        String type,
        String schedule,
        String plannedAmount,
        String rangeLow,
        String rangeHigh,
        String extraShiftAmount,
        UUID accountId,
        UUID earnerUserId,
        String matchMerchantKey) {}
