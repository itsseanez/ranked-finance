package com.rankedfinance.plan;

import com.rankedfinance.ranks.RankEvaluator;
import com.rankedfinance.ranks.RankToday;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * What the household's life events are expected to do to its monthly spending. Pure. These are
 * estimates for the plan's dates and the after-event target only: ranks never read them.
 */
public final class LifeEvents {

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private LifeEvents() {}

    /**
     * One expected change to monthly spending.
     *
     * @param monthlyDelta what a month's spending goes up by, below 0 when it goes down
     * @param startMonth the first of the plan's months it counts in, from 1
     */
    public record CostChange(
            String goalId, String name, LocalDate date, BigDecimal monthlyDelta, int startMonth) {}

    /**
     * Gold's target with every event's change counted.
     *
     * @param eventName the earliest event's name
     * @param eventCount how many events the target counts, at least 1
     */
    public record GoldAfterEvent(
            BigDecimal target, String eventName, LocalDate eventDate, int eventCount) {}

    /**
     * The changes the plan still counts, by the month they start in. The plan's months run from
     * today, so a change starts in the first one that ends after its date, and one whose date is
     * today or has passed counts from month 1.
     */
    public static List<CostChange> activeCostChanges(List<PlanGoal> goals, LocalDate today) {
        return active(goals, today).stream()
                .map(
                        goal ->
                                new CostChange(
                                        goal.id().toString(),
                                        goal.name(),
                                        goal.targetDate(),
                                        goal.monthlyCostChange(),
                                        UnreachableOptions.monthsAvailable(today, goal.targetDate())
                                                + 1))
                .sorted(
                        Comparator.comparingInt(CostChange::startMonth)
                                .thenComparing(CostChange::date)
                                .thenComparing(CostChange::goalId))
                .toList();
    }

    /** What the changes that have started by {@code month} add to its spending, together. */
    static BigDecimal deltaIn(List<CostChange> changes, int month) {
        BigDecimal delta = BigDecimal.ZERO;
        for (CostChange change : changes) {
            if (change.startMonth() <= month) {
                delta = delta.add(change.monthlyDelta());
            }
        }
        return delta;
    }

    /**
     * What Gold will ask for once every active change is in the household's spending. Empty without
     * one, while spending is unknown, and when the target stays the same.
     */
    public static Optional<GoldAfterEvent> goldAfterEvent(List<PlanGoal> goals, RankToday today) {
        List<PlanGoal> active = active(goals, today.today());
        Optional<BigDecimal> spending = today.facts().monthlySpending();
        if (active.isEmpty() || spending.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal delta =
                active.stream()
                        .map(PlanGoal::monthlyCostChange)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal target =
                spending.get()
                        .add(delta)
                        .max(ZERO)
                        .multiply(BigDecimal.valueOf(today.rules().spendingMonths()))
                        .setScale(2, RoundingMode.HALF_UP);
        BigDecimal now = RankEvaluator.goldTarget(spending, today.rules()).orElseThrow();
        if (target.compareTo(now) == 0) {
            return Optional.empty();
        }
        PlanGoal first = active.getFirst();
        return Optional.of(
                new GoldAfterEvent(target, first.name(), first.targetDate(), active.size()));
    }

    /** Goals whose cost change still counts, earliest date first; the id settles a tie. */
    private static List<PlanGoal> active(List<PlanGoal> goals, LocalDate today) {
        return goals.stream()
                .filter(goal -> goal.isCostChangeActive(today))
                .sorted(
                        Comparator.comparing(PlanGoal::targetDate)
                                .thenComparing(goal -> goal.id().toString()))
                .toList();
    }
}
