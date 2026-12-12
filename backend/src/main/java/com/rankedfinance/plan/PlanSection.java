package com.rankedfinance.plan;

import com.rankedfinance.ranks.Rank;
import java.util.List;

/** One part of the route: a rank's steps, or the goals in the gap after a rank. */
public sealed interface PlanSection {

    record RankSection(Rank rank, List<PlanStep> steps) implements PlanSection {
        public RankSection {
            steps = List.copyOf(steps);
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
}
