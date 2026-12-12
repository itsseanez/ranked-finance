package com.rankedfinance.plan;

import java.util.List;

/**
 * One part of the route.
 *
 * @param kind {@code rank} (a rank's steps) or {@code goals} (the goals in a gap)
 * @param rank for {@code rank}, the rank's key; otherwise null
 * @param afterRank for {@code goals}, the rank the gap follows; null before every rank
 * @param steps may be empty for a rank whose rule has no step to take; the page hides those
 * @param recovery true for the rank section that leads the route because a held rank is at risk or
 *     was dropped, even when none of its steps carries a recovery tag
 */
public record PlanSectionView(
        String kind, String rank, String afterRank, List<PlanStepView> steps, boolean recovery) {}
