package com.rankedfinance.plan;

import com.rankedfinance.ranks.Rank;
import java.util.List;

/**
 * The plan's shape for today, before any dates.
 *
 * @param reached the held rank and every rank below it whose rule is met today, lowest first
 * @param reachedSteps those ranks' steps, shown when the "Reached" line expands
 * @param route everything still to do, in order: "spend less than you bring in" when it applies,
 *     then any recovery, then rank sections and goal gaps
 */
public record PlanLayout(List<Rank> reached, List<PlanStep> reachedSteps, List<PlanSection> route) {
    public PlanLayout {
        reached = List.copyOf(reached);
        reachedSteps = List.copyOf(reachedSteps);
        route = List.copyOf(route);
    }

    /** True while the route starts with "spend less than you bring in", so no step has a date. */
    boolean cashFlowBlocked() {
        return route.stream().anyMatch(PlanSection.CashFlowSection.class::isInstance);
    }
}
