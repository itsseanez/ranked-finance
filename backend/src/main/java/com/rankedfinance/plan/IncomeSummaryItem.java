package com.rankedfinance.plan;

import java.util.UUID;

/**
 * One active income source on the Plan page. Money crosses as decimal strings.
 *
 * @param earnerName null without an earner, and for someone no longer in the household
 * @param estimatedShiftPay what one extra shift would pay, worked out from the planned pay; null
 *     when someone entered the amount, and when the source has no shifts to pick up
 */
public record IncomeSummaryItem(
        UUID id,
        String name,
        String type,
        String schedule,
        String monthlyAmount,
        String earnerName,
        String estimatedShiftPay) {}
