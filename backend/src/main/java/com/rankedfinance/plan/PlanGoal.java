package com.rankedfinance.plan;

import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/**
 * A personal goal, which can also be a life event. afterRank is the ladder gap it sits in (null
 * means before every rank); position orders goals within a gap, 0 to n-1. targetDate and accountId
 * are optional.
 *
 * @param targetAmount what to save; 0.00 for an event that only changes monthly spending
 * @param eventPreset the kind of life event it was started from, or null
 * @param monthlyCostChange what the event is expected to add to a month's spending from its date
 *     on, below 0 when a cost ends; 0.00 for none. With one, there is always a target date.
 * @param costChangeRetiredOn the day someone marked the cost change done, or null; it also retires
 *     by itself (see {@link #costChangeAutoRetiresOn})
 */
public record PlanGoal(
        UUID id,
        String name,
        BigDecimal targetAmount,
        LocalDate targetDate,
        UUID accountId,
        Rank afterRank,
        int position,
        LifeEventPreset eventPreset,
        BigDecimal monthlyCostChange,
        LocalDate costChangeRetiredOn) {

    /** Complete calendar months of real spending that replace the estimate. */
    private static final int MONTHS_OF_REAL_SPENDING = 2;

    public PlanGoal {
        monthlyCostChange = monthlyCostChange.setScale(2, RoundingMode.HALF_UP);
    }

    /** A goal that changes nothing about monthly spending. */
    public PlanGoal(
            UUID id,
            String name,
            BigDecimal targetAmount,
            LocalDate targetDate,
            UUID accountId,
            Rank afterRank,
            int position) {
        this(
                id,
                name,
                targetAmount,
                targetDate,
                accountId,
                afterRank,
                position,
                null,
                new BigDecimal("0.00"),
                null);
    }

    /** The fields a person sets, without its id and its place in the plan. */
    public record Details(
            String name,
            BigDecimal targetAmount,
            LocalDate targetDate,
            UUID accountId,
            LifeEventPreset eventPreset,
            BigDecimal monthlyCostChange,
            LocalDate costChangeRetiredOn) {}

    public boolean hasCostChange() {
        return monthlyCostChange.signum() != 0;
    }

    /** True for an event with nothing to save for: it takes no money and never holds a step up. */
    public boolean isPureCostChange() {
        return targetAmount.signum() == 0 && hasCostChange();
    }

    /**
     * The day real spending takes over from the estimate: once two complete calendar months have
     * passed after the event's month (June's event retires on September 1). Null without a cost
     * change or a date.
     */
    public LocalDate costChangeAutoRetiresOn() {
        return hasCostChange() && targetDate != null
                ? YearMonth.from(targetDate).plusMonths(MONTHS_OF_REAL_SPENDING + 1L).atDay(1)
                : null;
    }

    /** True once the estimate no longer counts: marked done by hand, or replaced by time. */
    public boolean isCostChangeRetired(LocalDate today) {
        if (!hasCostChange()) {
            return false;
        }
        LocalDate retiresOn = costChangeAutoRetiresOn();
        return costChangeRetiredOn != null || (retiresOn != null && !today.isBefore(retiresOn));
    }

    /** True while the plan counts the estimate, before its date (from that date on) and after. */
    public boolean isCostChangeActive(LocalDate today) {
        return hasCostChange() && targetDate != null && !isCostChangeRetired(today);
    }

    /** {@code upcoming}, {@code active}, or {@code retired}; null without a cost change. */
    public String costChangeState(LocalDate today) {
        if (!hasCostChange()) {
            return null;
        }
        if (isCostChangeRetired(today)) {
            return "retired";
        }
        return targetDate != null && targetDate.isAfter(today) ? "upcoming" : "active";
    }
}
