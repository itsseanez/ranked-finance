package com.rankedfinance.plan;

import java.math.BigDecimal;
import java.util.UUID;

/** One of the household's income sources: pay it expects, entered or confirmed by a person. */
public record IncomeSource(UUID id, Details details) {

    /**
     * What a person sets.
     *
     * @param plannedAmount the pay the plan counts on each payday
     * @param rangeLow the least a payday brings, or null
     * @param rangeHigh the most a payday brings, or null
     * @param extraShiftAmount what one extra shift pays, or null to estimate it (see {@link
     *     SteadyPay#effectiveShiftPay})
     * @param accountId the shared account it is paid into, or null
     * @param earnerUserId whose pay it is, for display only, or null
     * @param matchMerchantKey the merchant key of the deposits it stands for, or null
     * @param active false while paused: the plan leaves it out
     */
    public record Details(
            String name,
            IncomeType type,
            PaySchedule schedule,
            BigDecimal plannedAmount,
            BigDecimal rangeLow,
            BigDecimal rangeHigh,
            BigDecimal extraShiftAmount,
            UUID accountId,
            UUID earnerUserId,
            String matchMerchantKey,
            boolean active) {}

    public String name() {
        return details.name();
    }

    public IncomeType type() {
        return details.type();
    }

    public PaySchedule schedule() {
        return details.schedule();
    }

    public BigDecimal plannedAmount() {
        return details.plannedAmount();
    }

    public BigDecimal extraShiftAmount() {
        return details.extraShiftAmount();
    }

    public UUID accountId() {
        return details.accountId();
    }

    public UUID earnerUserId() {
        return details.earnerUserId();
    }

    public String matchMerchantKey() {
        return details.matchMerchantKey();
    }

    public boolean active() {
        return details.active();
    }
}
