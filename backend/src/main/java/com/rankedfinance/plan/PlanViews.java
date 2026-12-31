package com.rankedfinance.plan;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.plan.LifeEvents.GoldAfterEvent;
import com.rankedfinance.plan.PlanSection.CashFlowSection;
import com.rankedfinance.plan.PlanSection.GoalGap;
import com.rankedfinance.plan.PlanSection.RankSection;
import com.rankedfinance.plan.SteadyPay.ShiftPay;
import com.rankedfinance.plan.UnreachableOptions.ExtraShifts;
import com.rankedfinance.plan.UnreachableOptions.LaterDate;
import com.rankedfinance.plan.UnreachableOptions.SmallerGoal;
import com.rankedfinance.plan.UnreachableOptions.SpendLess;
import com.rankedfinance.plan.WaterfallResult.StepDate;
import com.rankedfinance.plan.WorkMore.TargetDate;
import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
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

    /** The step that shows what Gold will ask for after a life event. */
    private static final String GOLD_FUND = Rank.GOLD.key() + ":save_emergency_fund";

    /** What is free for the plan while more goes out than comes in. */
    private static final String NOTHING = "0.00";

    private static final String WAITING = "waiting";

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private PlanViews() {}

    /**
     * What one response is built from.
     *
     * @param guard present when the route starts with "spend less than you bring in"
     * @param options by step id, for the goals that miss their date and have any
     * @param goldAfterEvent present while a life event would move Gold's target
     */
    record Inputs(
            String currency,
            PayoffOrder payoffOrder,
            Optional<FreeMoney> free,
            PlanLayout layout,
            WaterfallResult dates,
            Map<UUID, Account> accounts,
            LocalDate today,
            Income income,
            Optional<SpendingGuard> guard,
            Map<String, UnreachableOptions> options,
            Optional<GoldAfterEvent> goldAfterEvent) {}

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
                case CashFlowSection cashFlow ->
                        route.add(
                                new PlanSectionView(
                                        "cash_flow",
                                        null,
                                        null,
                                        routeSteps(List.of(cashFlow.step()), counter, in),
                                        false));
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
                in.guard().isPresent() ? NOTHING : free.map(f -> money(f.free())).orElse(null),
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
                in.income().workMore().map(PlanViews::workMore).orElse(null),
                in.guard().isPresent());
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
                work.sourceType().key(),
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

    private static SpendingGuardView guard(SpendingGuard guard) {
        return new SpendingGuardView(
                money(guard.monthlyGap()),
                money(guard.averageIncome()),
                money(guard.averageSpending()),
                guard.months().stream().map(YearMonth::toString).toList(),
                guard.topCategories().stream()
                        .map(
                                c ->
                                        new CategoryAmountView(
                                                c.key(),
                                                c.name(),
                                                money(c.monthlyAmount()),
                                                c.sharePercent()))
                        .toList());
    }

    private static GoalOptionsView options(UnreachableOptions options) {
        LaterDate later = options.laterDate();
        SmallerGoal smaller = options.smallerGoal();
        SpendLess spend = options.spendLess();
        ExtraShifts shifts = options.extraShifts();
        return new GoalOptionsView(
                later == null
                        ? null
                        : new LaterDateOptionView(
                                later.projectedOn(),
                                money(later.targetAmount()),
                                later.monthsLater()),
                smaller == null
                        ? null
                        : new SmallerGoalOptionView(
                                money(smaller.reachableAmount()), smaller.targetDate()),
                spend == null
                        ? null
                        : new SpendLessOptionView(
                                money(spend.monthlyReduction()),
                                spend.targetDate(),
                                spend.categories().stream()
                                        .map(
                                                c ->
                                                        new CategorySpendView(
                                                                c.key(),
                                                                c.name(),
                                                                money(c.monthlyAverage())))
                                        .toList()),
                shifts == null
                        ? null
                        : new ExtraShiftsOptionView(
                                shifts.extraShiftsPerWeek(),
                                shifts.sourceName(),
                                shifts.sourceType().key(),
                                money(shifts.shiftPay()),
                                shifts.estimated(),
                                money(shifts.addedMonthly()),
                                shifts.projectedOn()));
    }

    /**
     * Numbers the unfinished steps along the route: the first is "now", the second "next". After
     * "spend less than you bring in", every later one is "waiting". A life event with nothing to
     * save for is nothing to finish, so it has no number and waits for nothing.
     */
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
            if (step.isPureCostChange()) {
                views.add(view(step, 0, "later", in));
                continue;
            }
            int number = ++counter.unfinished;
            String status;
            if (in.guard().isPresent()) {
                status = number == 1 ? "now" : WAITING;
            } else if (notStarted(step)) {
                status = "not_started";
            } else {
                status =
                        switch (number) {
                            case 1 -> "now";
                            case 2 -> "next";
                            default -> "later";
                        };
            }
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
        LocalDate projectedOn = date.projectedOn(in.today());
        PlanGoal goal = step.goal();
        LocalDate targetDate = goal == null ? null : goal.targetDate();
        // A waiting step isn't late: its date depends on spending less first.
        boolean waiting = status.equals(WAITING);
        boolean reachable = waiting || date.reaches(targetDate, in.today());
        boolean spendLess = step.action().equals(PlanSteps.SPEND_LESS);
        Account account = step.accountId() == null ? null : in.accounts().get(step.accountId());
        return new PlanStepView(
                step.id(),
                spendLess ? "cash_flow" : goal == null ? "rank" : "goal",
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
                waiting ? WAITING : key(date.outcome()),
                projectedOn,
                targetDate,
                reachable,
                goal == null ? null : goal.name(),
                goal == null ? null : key(goal.afterRank()),
                spendLess ? in.guard().map(PlanViews::guard).orElse(null) : null,
                in.options().containsKey(step.id()) ? options(in.options().get(step.id())) : null,
                goal == null || goal.eventPreset() == null ? null : goal.eventPreset().key(),
                goal != null && goal.hasCostChange() ? money(goal.monthlyCostChange()) : null,
                goal == null ? null : goal.costChangeState(in.today()),
                goal == null ? null : goal.costChangeRetiredOn(),
                goal == null ? null : goal.costChangeAutoRetiresOn(),
                step.id().equals(GOLD_FUND)
                        ? in.goldAfterEvent().map(PlanViews::afterEvent).orElse(null)
                        : null);
    }

    private static AfterEventTargetView afterEvent(GoldAfterEvent after) {
        return new AfterEventTargetView(
                money(after.target()), after.eventName(), after.eventDate(), after.eventCount());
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
