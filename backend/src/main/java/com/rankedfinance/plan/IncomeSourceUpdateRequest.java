package com.rankedfinance.plan;

import java.util.UUID;

/**
 * Change an income source. A null field leaves the value unchanged; clearRange,
 * clearExtraShiftAmount, clearAccount, and clearEarner unset those fields instead, and a blank
 * matchMerchantKey unsets it.
 */
public record IncomeSourceUpdateRequest(
        String name,
        String type,
        String schedule,
        String plannedAmount,
        String rangeLow,
        String rangeHigh,
        String extraShiftAmount,
        UUID accountId,
        UUID earnerUserId,
        String matchMerchantKey,
        Boolean active,
        Boolean clearRange,
        Boolean clearExtraShiftAmount,
        Boolean clearAccount,
        Boolean clearEarner) {}
