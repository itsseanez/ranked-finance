package com.rankedfinance.plan;

import com.rankedfinance.ranks.Rank;
import java.util.List;

/**
 * One part of the route: a rank's steps, the goals in the gap after a rank, or the step to spend
 * less than comes in.
 */
public sealed interface PlanSection {

    /**
     * @param recovery true for the rank whose steps lead the route because a held rank is at risk
     *     or was dropped, even when none of its steps is failing (a stale linked account can put a
     *     rank at risk with every step done)
     */
    record RankSection(Rank rank, List<PlanStep> steps, boolean recovery) implements PlanSection {
        public RankSection {
            steps = List.copyOf(steps);
        }

        public RankSection(Rank rank, List<PlanStep> steps) {
            this(rank, steps, false);
        }
    }

    /**
     * Goals in {@code position} order. {@code afterRank} null means before every rank. A gap that
     * leads the route holds the goals of every reached rank's gap, earlier ranks first, and carries
     * the highest reached rank.
     */
    record GoalGap(Rank afterRank, List<PlanStep> goals) implements PlanSection {
        public GoalGap {
            goals = List.copyOf(goals);
        }
    }

    /** "Spend less than you bring in", always first in the route; nothing after it has a date. */
    record CashFlowSection(PlanStep step) implements PlanSection {}
}
