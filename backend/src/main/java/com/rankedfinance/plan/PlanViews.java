package com.rankedfinance.plan;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.plan.PlanSection.GoalGap;
import com.rankedfinance.plan.PlanSection.RankSection;
import com.rankedfinance.plan.SteadyPay.ShiftPay;
import com.rankedfinance.plan.WaterfallResult.StepDate;
import com.rankedfinance.plan.WorkMore.TargetDate;
import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Shapes the dated plan into the Plan page's response. Pure. */
final class PlanViews {

    /** Steps whose progress is an amount filling up toward a target. */
    private static final Set<String> FILLING =
            Set.of("save_emergency_fund", "build_cover", "goal", "reach_livable");

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private PlanViews() {}

    /** What one response is built from. */
    record Inputs(
            String currency,
            PayoffOrder payoffOrder,
            Optional<FreeMoney> free,
            PlanLayout layout,
            WaterfallResult dates,
            Map<UUID, Account> accounts,
            LocalDate today,
            Income income) {}

    /**
     * The steady-pay part of the page.
     *
     * @param sources the active income sources
     * @param earnerNames by user id, for the earners still in the household
     */
    record Income(
            List<IncomeSource> sources,
            Map<UUID, String> earnerNames,
            Optional<ExtraPay> extraPay,
            Optional<WorkMore> workMore) {}

    static PlanResponse response(Inputs in) {
        List<PlanStepView> reachedSteps =
                in.layout().reachedSteps().stream()
                        .map(step -> view(step, 0, step.done() ? "done" : "later", in))
                        .toList();

        Counter counter = new Counter();
        List<PlanSectionView> route = new ArrayList<>();
        for (PlanSection section : in.layout().route()) {
            switch (section) {
                case RankSection rank ->
                        route.add(
                                new PlanSectionView(
                                        "rank",
                                        rank.rank().key(),
                                        null,
                                        routeSteps(rank.steps(), counter, in),
                                        rank.recovery()));
                case GoalGap gap ->
                        route.add(
                                new PlanSectionView(
                                        "goals",
                                        null,
                                        key(gap.afterRank()),
                                        routeSteps(gap.goals(), counter, in),
                                        false));
            }
        }

        Optional<FreeMoney> free = in.free();
        return new PlanResponse(
                in.currency(),
                in.payoffOrder().key(),
                free.map(f -> money(f.free())).orElse(null),
                free.map(f -> money(f.income())).orElse(null),
                free.map(f -> money(f.expenses())).orElse(null),
                free.map(FreeMoney::months).orElse(null),
                in.layout().reached().stream().map(Rank::key).toList(),
                reachedSteps,
                route,
                in.income().sources().isEmpty() ? "history" : "steady",
                in.income().sources().stream()
                        .map(s -> summary(s, in.income().earnerNames()))
                        .toList(),
                in.income().extraPay().map(PlanViews::extraPay).orElse(null),
                in.income().workMore().map(PlanViews::workMore).orElse(null));
    }

    private static IncomeSummaryItem summary(IncomeSource source, Map<UUID, String> earnerNames) {
        return new IncomeSummaryItem(
                source.id(),
                source.name(),
                source.type().key(),
                source.schedule().key(),
                money(SteadyPay.monthlyAmount(source)),
                source.earnerUserId() == null ? null : earnerNames.get(source.earnerUserId()),
                SteadyPay.effectiveShiftPay(source)
                        .filter(ShiftPay::estimated)
                        .map(shift -> money(shift.amount()))
                        .orElse(null));
    }

    private static ExtraPayView extraPay(ExtraPay extra) {
        return new ExtraPayView(
                extra.period().key(),
                money(extra.steadyMonthly()),
                money(extra.earnedIncome()),
                money(extra.extraAmount()),
                extra.stepId(),
                extra.stepDaysCloser(),
                key(extra.rank()),
                extra.rankDaysCloser());
    }

    private static WorkMoreView workMore(WorkMore work) {
        return new WorkMoreView(
                work.sourceId(),
                work.sourceName(),
                money(work.shiftPay()),
                work.estimated(),
                work.stepId(),
                key(work.rank()),
                date(work.baselineStep()),
                date(work.baselineRank()),
                work.scenarios().stream()
                        .map(
                                s ->
                                        new WorkMoreScenarioView(
                                                s.extraShifts(),
                                                money(s.addedMonthly()),
                                                date(s.step()),
                                                date(s.rank())))
                        .toList());
    }

    private static WorkMoreDateView date(TargetDate date) {
        return date == null
                ? null
                : new WorkMoreDateView(
                        key(date.outcome()),
                        date.projectedOn(),
                        date.daysSooner(),
                        date.monthsSooner());
    }

    /** Numbers the unfinished steps along the route: the first is "now", the second "next". */
    private static final class Counter {
        private int unfinished;
    }

    private static List<PlanStepView> routeSteps(List<PlanStep> steps, Counter counter, Inputs in) {
        List<PlanStepView> views = new ArrayList<>();
        for (PlanStep step : steps) {
            if (step.done()) {
                views.add(view(step, 0, "done", in));
                continue;
            }
            int number = ++counter.unfinished;
            String status =
                    notStarted(step)
                            ? "not_started"
                            : switch (number) {
                                case 1 -> "now";
                                case 2 -> "next";
                                default -> "later";
                            };
            views.add(view(step, number, status, in));
        }
        return views;
    }

    /** A goal with no linked account and nothing in it. */
    private static boolean notStarted(PlanStep step) {
        return step.goal() != null && step.accountId() == null && step.current() == null;
    }

    private static PlanStepView view(PlanStep step, int number, String status, Inputs in) {
        StepDate date =
                in.dates().steps().getOrDefault(step.id(), new StepDate(outcome(step), null));
        LocalDate projectedOn =
                date.outcome() == ProjectionOutcome.PROJECTED
                        ? in.today().plusMonths(date.months())
                        : null;
        PlanGoal goal = step.goal();
        LocalDate targetDate = goal == null ? null : goal.targetDate();
        boolean reachable =
                date.outcome() != ProjectionOutcome.NO_PACE
                        && !(targetDate != null
                                && projectedOn != null
                                && projectedOn.isAfter(targetDate));
        Account account = step.accountId() == null ? null : in.accounts().get(step.accountId());
        return new PlanStepView(
                step.id(),
                goal == null ? "rank" : "goal",
                number,
                key(step.rank()),
                step.action(),
                step.partIndex(),
                step.partCount(),
                step.accountId(),
                account == null ? null : account.name(),
                account == null ? null : account.institutionName(),
                money(step.current()),
                money(step.target()),
                percent(step),
                step.apr() == null ? null : step.apr().toPlainString(),
                step.lockedReason(),
                step.hint(),
                step.hintAccountId(),
                status,
                step.recovery(),
                step.daysLeft(),
                key(step.recoveryRank()),
                step.route(),
                key(date.outcome()),
                projectedOn,
                targetDate,
                reachable,
                goal == null ? null : goal.name(),
                goal == null ? null : key(goal.afterRank()));
    }

    /** A step the waterfall didn't date (a reached rank's): done, or nothing to go on. */
    private static ProjectionOutcome outcome(PlanStep step) {
        return step.done() ? ProjectionOutcome.REACHED : ProjectionOutcome.UNKNOWN;
    }

    /** How full a filling step is, floored, from 0 to 100; null for debts and unknown amounts. */
    private static Integer percent(PlanStep step) {
        if (!FILLING.contains(step.action())
                || step.current() == null
                || step.target() == null
                || step.target().signum() <= 0) {
            return null;
        }
        return step.current()
                .multiply(HUNDRED)
                .divide(step.target(), 0, RoundingMode.FLOOR)
                .max(BigDecimal.ZERO)
                .min(HUNDRED)
                .intValueExact();
    }

    private static String money(BigDecimal amount) {
        return amount == null ? null : amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String key(ProjectionOutcome outcome) {
        return outcome.name().toLowerCase(Locale.ROOT);
    }

    private static String key(Rank rank) {
        return rank == null ? null : rank.key();
    }
}
