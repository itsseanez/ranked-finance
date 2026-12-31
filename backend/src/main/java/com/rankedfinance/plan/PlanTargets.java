package com.rankedfinance.plan;

import com.rankedfinance.plan.PlanSection.CashFlowSection;
import com.rankedfinance.plan.PlanSection.GoalGap;
import com.rankedfinance.plan.PlanSection.RankSection;
import com.rankedfinance.ranks.Outcome;
import com.rankedfinance.ranks.Rank;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The two things extra money is measured against: Step 1 of the route and the next rank. Pure.
 *
 * @param step the first unfinished step that has something to finish, so never a life event with
 *     nothing to save for; null when the route is finished
 * @param rank the rank Step 1 works toward, or the lowest one not met today; null when all are met
 */
record PlanTargets(PlanStep step, Rank rank) {

    static PlanTargets of(PlanLayout layout, Map<Rank, Outcome> todayOutcomes) {
        PlanStep step =
                layout.route().stream()
                        .flatMap(section -> steps(section).stream())
                        .filter(s -> !s.done() && !s.isPureCostChange())
                        .findFirst()
                        .orElse(null);
        if (step != null && step.rank() != null && unmet(step.rank(), todayOutcomes)) {
            return new PlanTargets(step, step.rank());
        }
        Rank lowest =
                Arrays.stream(Rank.values())
                        .filter(rank -> unmet(rank, todayOutcomes))
                        .findFirst()
                        .orElse(null);
        return new PlanTargets(step, lowest);
    }

    static boolean unmet(Rank rank, Map<Rank, Outcome> todayOutcomes) {
        return todayOutcomes.get(rank) != Outcome.MET;
    }

    static List<PlanStep> steps(PlanSection section) {
        return switch (section) {
            case RankSection rank -> rank.steps();
            case GoalGap gap -> gap.goals();
            case CashFlowSection cashFlow -> List.of(cashFlow.step());
        };
    }

    String stepId() {
        return step == null ? null : step.id();
    }
}
