package com.rankedfinance.plan;

import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What picking up extra shifts would do to the plan's dates.
 *
 * @param shiftPay what one shift pays; {@code estimated} when no one entered it
 * @param stepId Step 1 of the route; null when the route is finished
 * @param rank the next rank; null when every rank is met
 * @param baselineStep Step 1's date as things are; null without a step
 * @param baselineRank the next rank's date as things are; null without a rank
 */
public record WorkMore(
        UUID sourceId,
        String sourceName,
        IncomeType sourceType,
        BigDecimal shiftPay,
        boolean estimated,
        String stepId,
        Rank rank,
        TargetDate baselineStep,
        TargetDate baselineRank,
        List<Scenario> scenarios) {

    /** The dates with {@code extraShifts} more shifts every week. */
    public record Scenario(
            int extraShifts, BigDecimal addedMonthly, TargetDate step, TargetDate rank) {}

    /**
     * One date, the same as the Plan page would show it.
     *
     * @param projectedOn only for {@code PROJECTED}
     * @param daysSooner how much earlier than the baseline, 0 or more; null for the baseline itself
     *     and when either has no date (a baseline at no pace, say)
     * @param monthsSooner the same in calendar months
     */
    public record TargetDate(
            ProjectionOutcome outcome,
            LocalDate projectedOn,
            Integer daysSooner,
            Integer monthsSooner) {}
}
