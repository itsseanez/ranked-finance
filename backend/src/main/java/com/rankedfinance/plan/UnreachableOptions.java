package com.rankedfinance.plan;

import com.rankedfinance.plan.LifeEvents.CostChange;
import com.rankedfinance.plan.PlanWaterfall.WaterfallInputs;
import com.rankedfinance.plan.SteadyPay.ShiftPay;
import com.rankedfinance.plan.WaterfallResult.StepDate;
import com.rankedfinance.ranks.RankToday.Flows;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * What would make a personal goal work when it misses its date at today's pace, in real numbers.
 * Each part is null when it doesn't apply, and none of them is a recommendation: the person picks.
 * Pure.
 *
 * <p>Every option changes one thing and leaves the rest of the plan as it is, so the steps ahead of
 * the goal still take their money first.
 */
public record UnreachableOptions(
        LaterDate laterDate,
        SmallerGoal smallerGoal,
        SpendLess spendLess,
        ExtraShifts extraShifts) {

    private static final int MOST_EXTRA_SHIFTS = 5;
    private static final int MOST_CATEGORIES = 3;

    /** Spending people can change month to month, unlike a bill, a loan, or care. */
    private static final Set<String> DISCRETIONARY =
            Set.of(
                    "food.restaurants",
                    "food.coffee",
                    "food.alcohol",
                    "food.groceries",
                    "shopping.general",
                    "shopping.clothing",
                    "shopping.electronics",
                    "shopping.home",
                    "entertainment.subscriptions",
                    "entertainment.events",
                    "entertainment.hobbies",
                    "travel.flights",
                    "travel.lodging",
                    "travel.other",
                    "personal.care",
                    "giving.gifts",
                    "transport.rideshare");

    /**
     * The whole amount, on the date the plan reaches it.
     *
     * @param monthsLater calendar months after the target date, at least 1
     */
    public record LaterDate(LocalDate projectedOn, BigDecimal targetAmount, int monthsLater) {}

    /** What the goal holds by its date, in whole dollars. */
    public record SmallerGoal(BigDecimal reachableAmount, LocalDate targetDate) {}

    /**
     * The whole amount by its date, by spending less.
     *
     * @param monthlyReduction whole dollars a month
     * @param categories up to three to look at first, the biggest first; can be empty
     */
    public record SpendLess(
            BigDecimal monthlyReduction, LocalDate targetDate, List<CategorySpend> categories) {
        public SpendLess {
            categories = List.copyOf(categories);
        }
    }

    /**
     * @param name the category's name, or its key when the name wasn't given
     */
    public record CategorySpend(String key, String name, BigDecimal monthlyAverage) {}

    /**
     * The whole amount by its date, by working more. Only for someone with shifts to pick up.
     *
     * @param estimated true when no one entered what a shift pays
     * @param projectedOn when the plan then reaches it, on or before the target date
     */
    public record ExtraShifts(
            int extraShiftsPerWeek,
            String sourceName,
            IncomeType sourceType,
            BigDecimal shiftPay,
            boolean estimated,
            BigDecimal addedMonthly,
            LocalDate projectedOn) {}

    /**
     * What the options are worked out from.
     *
     * @param dates the plan's dates as things are, from {@code layout} and {@code waterfall}
     * @param sources the active income sources, in the household's order
     */
    record Inputs(
            PlanLayout layout,
            WaterfallResult dates,
            WaterfallInputs waterfall,
            List<IncomeSource> sources,
            Flows flows,
            LocalDate today) {}

    /**
     * The unfinished goals that miss their date at today's pace, or never finish. Empty while the
     * plan first asks to spend less than comes in (its goals wait, they aren't late), and when what
     * is free for the plan is unknown. A life event with nothing to save for is never late.
     */
    static List<PlanStep> unreachable(Inputs in) {
        if (in.layout().cashFlowBlocked() || in.waterfall().free().isEmpty()) {
            return List.of();
        }
        return in.layout().route().stream()
                .flatMap(section -> PlanTargets.steps(section).stream())
                .filter(step -> step.goal() != null && !step.done() && !step.isPureCostChange())
                .filter(
                        step ->
                                !in.dates()
                                        .steps()
                                        .get(step.id())
                                        .reaches(step.goal().targetDate(), in.today()))
                .toList();
    }

    /**
     * The options of each {@link #unreachable} goal, by step id. A goal with nothing to offer has
     * no entry.
     */
    static Map<String, UnreachableOptions> of(Inputs in, Map<String, String> categoryNames) {
        Map<String, UnreachableOptions> options = new HashMap<>();
        for (PlanStep step : unreachable(in)) {
            UnreachableOptions found = options(step, in, categoryNames);
            if (found.any()) {
                options.put(step.id(), found);
            }
        }
        return options;
    }

    private boolean any() {
        return laterDate != null || smallerGoal != null || spendLess != null || extraShifts != null;
    }

    private static UnreachableOptions options(
            PlanStep step, Inputs in, Map<String, String> categoryNames) {
        LocalDate targetDate = step.goal().targetDate();
        if (targetDate == null) {
            return new UnreachableOptions(null, null, null, null);
        }
        int months = monthsAvailable(in.today(), targetDate);
        return new UnreachableOptions(
                laterDate(step, in),
                targetDate.isAfter(in.today()) ? smallerGoal(step, months, in) : null,
                months >= 1 ? spendLess(step, months, in, categoryNames) : null,
                months >= 1 ? extraShifts(step, months, in) : null);
    }

    /**
     * How many of the plan's months end on or before the target date: the plan's dates are whole
     * months from today, and one month from January 31 is February 28. 0 for a date that passed.
     */
    static int monthsAvailable(LocalDate today, LocalDate targetDate) {
        int months = 0;
        while (months < PlanWaterfall.MAX_MONTHS
                && !today.plusMonths(months + 1L).isAfter(targetDate)) {
            months++;
        }
        return months;
    }

    /** Null at no pace: there is no later date to give. */
    private static LaterDate laterDate(PlanStep step, Inputs in) {
        StepDate date = in.dates().steps().get(step.id());
        LocalDate projectedOn = date.projectedOn(in.today());
        if (projectedOn == null) {
            return null;
        }
        long later =
                ChronoUnit.MONTHS.between(
                        YearMonth.from(step.goal().targetDate()), YearMonth.from(projectedOn));
        return new LaterDate(
                projectedOn, step.goal().targetAmount(), Math.max(1, Math.toIntExact(later)));
    }

    private static SmallerGoal smallerGoal(PlanStep step, int months, Inputs in) {
        BigDecimal amount =
                PlanWaterfall.goalAmountByMonth(in.layout(), in.waterfall(), step.id(), months);
        return amount.signum() > 0 && amount.compareTo(step.goal().targetAmount()) < 0
                ? new SmallerGoal(amount, step.goal().targetDate())
                : null;
    }

    /**
     * Searches for the smallest cut in whole dollars, up to everything spent, with the most that
     * life events add to it before the goal's date. The upper bound is always a cut that was tried
     * and works, so the answer does too, even where a bigger cut isn't sooner (it can start the
     * next debt's interest a month early).
     */
    private static SpendLess spendLess(
            PlanStep step, int months, Inputs in, Map<String, String> categoryNames) {
        FreeMoney free = in.waterfall().free().orElseThrow();
        int works =
                free.expenses()
                        .add(mostAdded(in.waterfall().costChanges(), months))
                        .setScale(0, RoundingMode.FLOOR)
                        .min(BigDecimal.valueOf(Integer.MAX_VALUE))
                        .intValueExact();
        if (works < 1
                || finish(step, months, in, in.waterfall().withSpendingCut(dollars(works)))
                        .isEmpty()) {
            return null;
        }
        int tooSmall = 0;
        while (works - tooSmall > 1) {
            int cut = tooSmall + (works - tooSmall) / 2;
            if (finish(step, months, in, in.waterfall().withSpendingCut(dollars(cut)))
                    .isPresent()) {
                works = cut;
            } else {
                tooSmall = cut;
            }
        }
        return new SpendLess(
                dollars(works), step.goal().targetDate(), categories(in.flows(), categoryNames));
    }

    /** The most the changes add to a month's spending in months 1 to {@code months}, at least 0. */
    private static BigDecimal mostAdded(List<CostChange> changes, int months) {
        return changes.stream()
                .map(CostChange::startMonth)
                .filter(month -> month <= months)
                .map(month -> LifeEvents.deltaIn(changes, month))
                .reduce(BigDecimal.ZERO, BigDecimal::max);
    }

    /** The biggest categories people can change, or the biggest of all when there are none. */
    private static List<CategorySpend> categories(Flows flows, Map<String, String> names) {
        if (flows.spendingMonths().isEmpty()) {
            return List.of();
        }
        List<CategorySpending> all =
                CategorySpending.averages(flows.monthlyTotals(), flows.spendingMonths());
        List<CategorySpending> changeable =
                all.stream().filter(c -> DISCRETIONARY.contains(c.key())).toList();
        return (changeable.isEmpty() ? all : changeable)
                .stream()
                        .limit(MOST_CATEGORIES)
                        .map(
                                c ->
                                        new CategorySpend(
                                                c.key(),
                                                names.getOrDefault(c.key(), c.key()),
                                                c.monthlyAverage()))
                        .toList();
    }

    /** The fewest extra shifts a week that work; null without shifts to pick up. */
    private static ExtraShifts extraShifts(PlanStep step, int months, Inputs in) {
        Optional<IncomeSource> source = WorkMoreCalculator.primaryShiftSource(in.sources());
        if (source.isEmpty()) {
            return null;
        }
        ShiftPay shift = SteadyPay.effectiveShiftPay(source.get()).orElseThrow();
        FreeMoney free = in.waterfall().free().orElseThrow();
        for (int shifts = 1; shifts <= MOST_EXTRA_SHIFTS; shifts++) {
            BigDecimal added = WorkMoreCalculator.addedMonthly(shift, shifts);
            OptionalInt finish = finish(step, months, in, free.earningMore(added));
            if (finish.isPresent()) {
                return new ExtraShifts(
                        shifts,
                        source.get().name(),
                        source.get().type(),
                        shift.amount(),
                        shift.estimated(),
                        added,
                        in.today().plusMonths(finish.getAsInt()));
            }
        }
        return null;
    }

    /** The month the goal finishes in with {@code free}; empty when that is past its date. */
    private static OptionalInt finish(PlanStep step, int months, Inputs in, FreeMoney free) {
        return finish(step, months, in, in.waterfall().withFree(free));
    }

    /** The month the goal finishes in with {@code waterfall}; empty when that is past its date. */
    private static OptionalInt finish(
            PlanStep step, int months, Inputs in, WaterfallInputs waterfall) {
        return PlanWaterfall.finishMonth(in.layout(), waterfall, step.id(), months);
    }

    private static BigDecimal dollars(int amount) {
        return BigDecimal.valueOf(amount).setScale(2);
    }
}
