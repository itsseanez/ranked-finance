package com.rankedfinance.plan;

import java.util.UUID;

/**
 * One income source in Settings. Money crosses as decimal strings.
 *
 * @param monthlyAmount what the plan counts on from it each month while it is active
 * @param shiftPay what one extra shift pays, entered or estimated; null when it has none
 * @param shiftPayEstimated true when {@code shiftPay} was worked out from the planned pay
 * @param accountName null without an account
 * @param earnerName null without an earner, and for someone no longer in the household
 */
public record IncomeSourceView(
        UUID id,
        String name,
        String type,
        String schedule,
        String plannedAmount,
        String monthlyAmount,
        String rangeLow,
        String rangeHigh,
        String extraShiftAmount,
        String shiftPay,
        boolean shiftPayEstimated,
        UUID accountId,
        String accountName,
        UUID earnerUserId,
        String earnerName,
        String matchMerchantKey,
        boolean active) {}
