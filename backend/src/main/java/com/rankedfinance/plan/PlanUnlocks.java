package com.rankedfinance.plan;

import com.rankedfinance.ranks.Projection;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankToday;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Which rank a met one waits for ("Unlocks with Gold"), once the plan's choice for low-rate loans
 * is known. Building cover for a loan grows the same emergency fund Gold asks for, so it reads as
 * part of Gold. Paying the loan off is Platinum's own work. Pure: no database, no clock.
 */
final class PlanUnlocks {

    private PlanUnlocks() {}

    /**
     * {@code dates} with Gold named in place of Platinum when Gold isn't met yet and building cover
     * is all Platinum still needs; otherwise unchanged.
     */
    static Map<Rank, Projection> name(
            Map<Rank, Projection> dates, RankToday today, PlanLayout layout) {
        if (today.result().statuses().get(Rank.GOLD).met() || !onlyCoverLeft(layout)) {
            return dates;
        }
        Map<Rank, Projection> named = new EnumMap<>(dates);
        named.replaceAll(
                (rank, date) ->
                        date.unlocksWith() == Rank.PLATINUM
                                ? new Projection(date.outcome(), date.projectedOn(), Rank.GOLD)
                                : date);
        return named;
    }

    private static boolean onlyCoverLeft(PlanLayout layout) {
        List<PlanStep> left =
                layout.route().stream()
                        .filter(PlanSection.RankSection.class::isInstance)
                        .map(PlanSection.RankSection.class::cast)
                        .filter(section -> section.rank() == Rank.PLATINUM)
                        .flatMap(section -> section.steps().stream())
                        .filter(step -> !step.done())
                        .toList();
        return !left.isEmpty()
                && left.stream().allMatch(step -> step.action().equals("build_cover"));
    }
}
