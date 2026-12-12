package com.rankedfinance.plan;

import com.rankedfinance.ranks.Projection;
import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.util.Map;

/**
 * What {@link PlanWaterfall#run} worked out: when each step of the route finishes, and each rank's
 * date after stacking.
 *
 * @param steps by step id, one entry for every step in the route
 * @param ranks one entry for every rank, from {@link com.rankedfinance.ranks.RankProjection#stack}
 */
public record WaterfallResult(Map<String, StepDate> steps, Map<Rank, Projection> ranks) {

    public WaterfallResult {
        steps = Map.copyOf(steps);
        ranks = Map.copyOf(ranks);
    }

    /**
     * One step's date.
     *
     * <ul>
     *   <li>{@code REACHED}: the step is already done today.
     *   <li>{@code PROJECTED}: it finishes {@code months} months from today (0 means now).
     *   <li>{@code NO_PACE}: it never finishes within 600 months at this pace.
     *   <li>{@code UNKNOWN}: an action step, which takes no money, or free money is unknown.
     * </ul>
     *
     * @param months only for {@code PROJECTED}
     * @param monthlyAmount the money it gets in its first month as the current step; null when it
     *     gets none
     */
    public record StepDate(ProjectionOutcome outcome, Integer months, BigDecimal monthlyAmount) {}
}
