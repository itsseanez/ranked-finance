package com.rankedfinance.plan;

import com.rankedfinance.plan.LifeEvents.CostChange;
import com.rankedfinance.plan.WaterfallResult.StepDate;
import com.rankedfinance.ranks.Outcome;
import com.rankedfinance.ranks.OwnProjection;
import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankProjection;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Dates the plan by simulating months of free money flowing down the route. Pure: data and the date
 * go in, a result comes out. The dates are estimates for display only and never change a rank.
 *
 * <p>Month 0 is now: no money flows, but a step that needs none (a fund already full) finishes
 * then. From month 1 on, each month's free money goes to the current step; whatever is left when it
 * finishes moves on to the next step in the same month. The rules are in docs/design.md, "The
 * waterfall's assumptions". While the route starts with "spend less than you bring in", nothing is
 * free for the plan and no step after it gets a date.
 *
 * <p>A life event's expected change to monthly spending counts from its month on: it moves what is
 * free and every target worked out from spending (Gold's, a covered loan's, Diamond to Legend's). A
 * step finished before then, or done today, stays finished: the estimate never takes anything back.
 */
public final class PlanWaterfall {

    /** Fifty years, as in {@link RankProjection}: anything further out is "not at your pace". */
    static final int MAX_MONTHS = 600;

    /** Steps that are something to do rather than an amount to reach: they take no money. */
    private static final Set<String> ACTIONS =
            Set.of("add_account", "choose_emergency_fund", "enter_apr");

    /** Steps that fill the one emergency-fund account. */
    private static final Set<String> FUND = Set.of("save_emergency_fund", "build_cover");

    private static final BigDecimal TWELVE_HUNDRED = BigDecimal.valueOf(1200);

    private PlanWaterfall() {}

    /**
     * What the waterfall needs besides the route.
     *
     * @param free money free for the plan each month; empty when there's too little history
     * @param growingAssets invested assets that grow ({@code LegendAssets}), today
     * @param otherLivable the rest of what Diamond to Legend count (cash, rental equity), which
     *     doesn't grow
     * @param monthlyContributions entered payroll contributions, added to growing every month
     * @param annualGrowth the stored after-inflation growth rate, such as 0.07
     * @param costChanges every expected change to monthly spending the plan counts, wherever its
     *     goal sits in the route
     * @param goldMonths how many months of spending Gold asks for
     * @param livableYears how many years of spending each rank from Diamond to Legend asks for
     * @param spendingCut hypothetical monthly spending cut (from "spend less"), kept separate from
     *     {@code free.expenses()} so spending-scaled targets stay anchored to real baseline
     *     spending
     */
    public record WaterfallInputs(
            Optional<FreeMoney> free,
            BigDecimal growingAssets,
            BigDecimal otherLivable,
            BigDecimal monthlyContributions,
            BigDecimal annualGrowth,
            List<CostChange> costChanges,
            int goldMonths,
            Map<Rank, Integer> livableYears,
            BigDecimal spendingCut) {

        /** Read only with a cost change, and these inputs have none. */
        private static final Map<Rank, Integer> DEFAULT_LIVABLE_YEARS =
                Map.of(Rank.DIAMOND, 1, Rank.MASTER, 5, Rank.GRANDMASTER, 15, Rank.LEGEND, 25);

        public WaterfallInputs {
            costChanges = List.copyOf(costChanges);
            livableYears = Map.copyOf(livableYears);
            spendingCut = spendingCut == null ? BigDecimal.ZERO : spendingCut;
        }

        /** With no life events, so spending stays the same and no target moves. */
        public WaterfallInputs(
                Optional<FreeMoney> free,
                BigDecimal growingAssets,
                BigDecimal otherLivable,
                BigDecimal monthlyContributions,
                BigDecimal annualGrowth) {
            this(
                    free,
                    growingAssets,
                    otherLivable,
                    monthlyContributions,
                    annualGrowth,
                    List.of(),
                    3,
                    DEFAULT_LIVABLE_YEARS,
                    BigDecimal.ZERO);
        }

        /** With life events and no hypothetical spending cut. */
        public WaterfallInputs(
                Optional<FreeMoney> free,
                BigDecimal growingAssets,
                BigDecimal otherLivable,
                BigDecimal monthlyContributions,
                BigDecimal annualGrowth,
                List<CostChange> costChanges,
                int goldMonths,
                Map<Rank, Integer> livableYears) {
            this(
                    free,
                    growingAssets,
                    otherLivable,
                    monthlyContributions,
                    annualGrowth,
                    costChanges,
                    goldMonths,
                    livableYears,
                    BigDecimal.ZERO);
        }

        WaterfallInputs withFree(FreeMoney other) {
            return new WaterfallInputs(
                    Optional.of(other),
                    growingAssets,
                    otherLivable,
                    monthlyContributions,
                    annualGrowth,
                    costChanges,
                    goldMonths,
                    livableYears,
                    spendingCut);
        }

        WaterfallInputs withSpendingCut(BigDecimal cut) {
            return new WaterfallInputs(
                    free,
                    growingAssets,
                    otherLivable,
                    monthlyContributions,
                    annualGrowth,
                    costChanges,
                    goldMonths,
                    livableYears,
                    cut);
        }
    }

    /**
     * Dates every step in {@code layout}'s route and every rank.
     *
     * @param todayOutcomes each rank's own outcome today; a rank met today is REACHED on its own,
     *     then {@link RankProjection#stack} decides what it shows
     */
    public static WaterfallResult run(
            PlanLayout layout,
            Map<Rank, Outcome> todayOutcomes,
            WaterfallInputs in,
            LocalDate today) {
        List<PlanStep> steps = steps(layout);
        Map<String, StepDate> dates =
                in.free().isPresent() ? simulate(steps, in, in.free().get()) : unknown(steps);

        Map<Rank, OwnProjection> own = new EnumMap<>(Rank.class);
        for (Rank rank : Rank.values()) {
            own.put(rank, own(rank, steps, dates, todayOutcomes, in.free().isPresent()));
        }
        return new WaterfallResult(dates, RankProjection.stack(own, today));
    }

    /**
     * When each step that takes money finishes, in months from now with the part of the month it
     * finishes in, if {@code lumpSum} goes to the plan today. A step that never finishes has no
     * entry, and nothing has one while free money is unknown.
     *
     * <p>Finer than {@link #run}'s whole months, for comparing two versions of the plan: money
     * arrives evenly over a month, so a step that takes half of a month's money finishes halfway
     * through it. For the same reason a debt whose turn comes partway through a month gains
     * interest for the rest of it only. {@code run} charges it the whole month, which is careful
     * for a date but would make a small lump sum look like it pushes the next debt back.
     */
    static Map<String, BigDecimal> finishTimes(
            PlanLayout layout, WaterfallInputs in, BigDecimal lumpSum) {
        if (in.free().isEmpty()) {
            return Map.of();
        }
        Map<String, BigDecimal> times = new HashMap<>();
        flow(steps(layout), in, in.free().get(), lumpSum, true, MAX_MONTHS)
                .finished()
                .forEach((id, finish) -> times.put(id, finish.time()));
        return times;
    }

    /**
     * The month a goal finishes in, as {@link #run} dates it, or empty when that is after {@code
     * lastMonth}. It simulates only that far, and only the steps up to the goal, so trying many
     * amounts of free money stays cheap. Free money must be known.
     */
    static OptionalInt finishMonth(
            PlanLayout layout, WaterfallInputs in, String goalStepId, int lastMonth) {
        Finish finish =
                flow(
                                stepsThrough(layout, goalStepId),
                                in,
                                in.free().orElseThrow(),
                                BigDecimal.ZERO,
                                false,
                                lastMonth)
                        .finished()
                        .get(goalStepId);
        return finish == null ? OptionalInt.empty() : OptionalInt.of(finish.month());
    }

    /**
     * What a goal holds after {@code monthsAvailable} months of the plan: what it has today plus
     * what the plan has put into it by then, in whole dollars rounded down, never below 0. Free
     * money must be known.
     */
    static BigDecimal goalAmountByMonth(
            PlanLayout layout, WaterfallInputs in, String goalStepId, int monthsAvailable) {
        List<PlanStep> steps = stepsThrough(layout, goalStepId);
        Sim sim =
                flow(steps, in, in.free().orElseThrow(), BigDecimal.ZERO, false, monthsAvailable)
                        .sim();
        BigDecimal today = steps.getLast().current();
        return sim.amounts
                .getOrDefault(goalStepId, BigDecimal.ZERO)
                .add(today == null ? BigDecimal.ZERO : today)
                .max(BigDecimal.ZERO)
                .setScale(0, RoundingMode.FLOOR)
                .setScale(2);
    }

    /** The route up to and including the step; nothing after it changes when it finishes. */
    private static List<PlanStep> stepsThrough(PlanLayout layout, String stepId) {
        List<PlanStep> through = new ArrayList<>();
        for (PlanStep step : steps(layout)) {
            through.add(step);
            if (step.id().equals(stepId)) {
                return through;
            }
        }
        throw new IllegalArgumentException("The step isn't in the route");
    }

    private static List<PlanStep> steps(PlanLayout layout) {
        List<PlanStep> steps = new ArrayList<>();
        for (PlanSection section : layout.route()) {
            steps.addAll(PlanTargets.steps(section));
        }
        return steps;
    }

    /** With free money unknown, nothing that needs money has a date. */
    private static Map<String, StepDate> unknown(List<PlanStep> steps) {
        Map<String, StepDate> dates = new LinkedHashMap<>();
        for (PlanStep step : steps) {
            dates.put(
                    step.id(),
                    step.done()
                            ? new StepDate(ProjectionOutcome.REACHED, null)
                            : new StepDate(ProjectionOutcome.UNKNOWN, null));
        }
        return dates;
    }

    /**
     * When a step finishes.
     *
     * @param month the month it finishes in, 0 for now
     * @param time the same as a point in time: 1.5 is halfway through month 2
     */
    private record Finish(int month, BigDecimal time) {}

    /**
     * What running the months came to.
     *
     * @param finished when each step that takes money finishes, by step id
     * @param sim the amounts as the last month left them
     */
    private record Flowed(Map<String, Finish> finished, Sim sim) {}

    /**
     * Runs the months and returns when each step that takes money finishes.
     *
     * @param lumpSum money for the plan in month 0, on top of each month's free money
     * @param partMonths see {@link #finishTimes}
     * @param maxMonths the last month to run
     */
    private static Flowed flow(
            List<PlanStep> steps,
            WaterfallInputs in,
            FreeMoney freeMoney,
            BigDecimal lumpSum,
            boolean partMonths,
            int maxMonths) {
        Sim sim = new Sim(in, partMonths);
        BigDecimal growth = BigDecimal.ONE.add(monthlyRate(in.annualGrowth()));
        // Spending more than you bring in: nothing moves after today, unless a cost is to end.
        boolean costEnds =
                in.costChanges().stream().anyMatch(change -> change.monthlyDelta().signum() < 0);
        BigDecimal todayFree = freeMoney.free().add(in.spendingCut());
        int lastMonth = todayFree.signum() < 0 && !costEnds ? 0 : maxMonths;

        Map<String, Finish> finished = new HashMap<>();
        BigDecimal time = BigDecimal.ZERO;
        int next = 0;
        for (int month = 0; month <= lastMonth && next < steps.size(); month++) {
            BigDecimal monthFree = sim.startMonth(month, freeMoney);
            BigDecimal money = month == 0 ? lumpSum : sim.monthly;
            BigDecimal livableBefore = sim.livable();
            if (month > 0 && monthFree.signum() >= 0) {
                sim.growing =
                        sim.growing
                                .multiply(growth, MathContext.DECIMAL64)
                                .add(in.monthlyContributions());
            }
            while (next < steps.size()) {
                PlanStep step = steps.get(next);
                if (blocks(step)) {
                    return new Flowed(finished, sim);
                }
                if (!step.done() && !isAction(step) && !step.isPureCostChange()) {
                    Optional<BigDecimal> left = sim.advance(step, month, money);
                    if (left.isEmpty()) {
                        break;
                    }
                    money = left.get();
                    if (month > 0) {
                        BigDecimal part =
                                step.action().equals("reach_livable")
                                        ? part(
                                                sim.target(step).subtract(livableBefore),
                                                sim.livable().subtract(livableBefore))
                                        : part(sim.monthly.subtract(money), sim.monthly);
                        // Never before the step ahead of it.
                        time = time.max(BigDecimal.valueOf(month - 1L).add(part));
                    }
                    finished.put(step.id(), new Finish(month, time));
                }
                next++;
            }
        }
        return new Flowed(finished, sim);
    }

    /** {@code done / all} from 0 to 1; 0 when there is nothing to divide by. */
    private static BigDecimal part(BigDecimal done, BigDecimal all) {
        return all.signum() <= 0
                ? BigDecimal.ZERO
                : done.divide(all, MathContext.DECIMAL64).max(BigDecimal.ZERO).min(BigDecimal.ONE);
    }

    private static Map<String, StepDate> simulate(
            List<PlanStep> steps, WaterfallInputs in, FreeMoney freeMoney) {
        Map<String, Finish> finished =
                flow(steps, in, freeMoney, BigDecimal.ZERO, false, MAX_MONTHS).finished();
        Map<String, StepDate> dates = new LinkedHashMap<>();
        // Once a money step never finishes, everything after it is not at your pace, action
        // steps included. The same goes for everything after "spend less than you bring in".
        boolean stuck = false;
        for (PlanStep step : steps) {
            StepDate date;
            if (step.done()) {
                date = new StepDate(ProjectionOutcome.REACHED, null);
            } else if (step.isPureCostChange()) {
                date = new StepDate(ProjectionOutcome.UNKNOWN, null); // nothing to finish
            } else if (blocks(step)) {
                stuck = true;
                date = new StepDate(ProjectionOutcome.UNKNOWN, null);
            } else if (isAction(step)) {
                date =
                        new StepDate(
                                stuck ? ProjectionOutcome.NO_PACE : ProjectionOutcome.UNKNOWN,
                                null);
            } else if (finished.containsKey(step.id())) {
                date = new StepDate(ProjectionOutcome.PROJECTED, finished.get(step.id()).month());
            } else {
                stuck = true;
                date = new StepDate(ProjectionOutcome.NO_PACE, null);
            }
            dates.put(step.id(), date);
        }
        return dates;
    }

    /** The running state of the simulation. */
    private static final class Sim {
        private final WaterfallInputs in;

        /** What this month brings, never below 0. */
        private BigDecimal monthly = BigDecimal.ZERO;

        /** What life events have added to a month's spending by now, below 0 for less. */
        private BigDecimal addedSpending = BigDecimal.ZERO;

        private final boolean partMonths;

        /** Money the plan has put into the emergency fund so far: every fund step shares it. */
        private BigDecimal fundAdded = BigDecimal.ZERO;

        /** A debt's balance, or the money put toward a goal, once the step has been current. */
        private final Map<String, BigDecimal> amounts = new HashMap<>();

        private BigDecimal growing;

        Sim(WaterfallInputs in, boolean partMonths) {
            this.in = in;
            this.partMonths = partMonths;
            this.growing = in.growingAssets();
        }

        /**
         * Counts the changes that have started by this month (none in month 0, which is now).
         * Spending never drops below nothing, so the targets drop by no more than what is spent.
         *
         * @return what is free this month, below 0 when more goes out than comes in
         */
        BigDecimal startMonth(int month, FreeMoney base) {
            BigDecimal free;
            if (month > 0 && !in.costChanges().isEmpty()) {
                BigDecimal delta = LifeEvents.deltaIn(in.costChanges(), month);
                BigDecimal monthExpenses =
                        base.expenses().add(delta).subtract(in.spendingCut()).max(BigDecimal.ZERO);
                free = base.income().subtract(monthExpenses);
                // Targets follow life-event spending changes against the real baseline, not a
                // hypothetical spend-less cut.
                addedSpending = delta.max(base.expenses().max(BigDecimal.ZERO).negate());
            } else {
                free = base.free().add(in.spendingCut());
                addedSpending = BigDecimal.ZERO;
            }
            monthly = free.max(BigDecimal.ZERO);
            return free;
        }

        /** The amount the step asks for this month: a multiple of spending moves with it. */
        BigDecimal target(PlanStep step) {
            if (addedSpending.signum() == 0) {
                return step.target();
            }
            long months =
                    switch (step.action()) {
                        case "save_emergency_fund" ->
                                step.rank() == Rank.GOLD ? in.goldMonths() : 0;
                        case "build_cover" -> in.goldMonths(); // Gold's target plus the loans
                        case "reach_livable" -> in.livableYears().get(step.rank()) * 12L;
                        default -> 0;
                    };
            return step.target()
                    .add(addedSpending.multiply(BigDecimal.valueOf(months)))
                    .max(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);
        }

        /**
         * One month's turn for the current step. Returns the money left when the step finishes this
         * month, or empty when it is still unfinished (and has taken everything it could).
         */
        Optional<BigDecimal> advance(PlanStep step, int month, BigDecimal money) {
            return switch (step.action()) {
                case "pay_off_debt" -> payDebt(step, month, money);
                case "reach_livable" -> reachLivable(step, money);
                default ->
                        FUND.contains(step.action())
                                ? fillFund(step, money)
                                : fillGoal(step, money);
            };
        }

        /**
         * The current debt gains a month's interest, then takes the payment. With no money this
         * month it waits, so a step that becomes current with nothing left starts next month. In
         * month 0 only a lump sum pays, before any interest.
         */
        private Optional<BigDecimal> payDebt(PlanStep step, int month, BigDecimal money) {
            BigDecimal balance = amounts.getOrDefault(step.id(), step.current());
            if (balance.signum() <= 0) {
                return Optional.of(money);
            }
            if (money.signum() <= 0) {
                return Optional.empty();
            }
            BigDecimal apr = step.apr() == null ? BigDecimal.ZERO : step.apr();
            BigDecimal rate =
                    month == 0
                            ? BigDecimal.ZERO
                            : apr.divide(TWELVE_HUNDRED, MathContext.DECIMAL64);
            if (partMonths) {
                // The money left is also the part of the month left.
                rate = rate.multiply(part(money, monthly), MathContext.DECIMAL64);
            }
            balance =
                    balance.multiply(BigDecimal.ONE.add(rate), MathContext.DECIMAL64)
                            .setScale(2, RoundingMode.HALF_UP);
            BigDecimal payment = money.min(balance);
            balance = balance.subtract(payment);
            amounts.put(step.id(), balance);
            return balance.signum() <= 0 ? Optional.of(money.subtract(payment)) : Optional.empty();
        }

        /** Every emergency-fund step fills the same account: each starts where the last left it. */
        private Optional<BigDecimal> fillFund(PlanStep step, BigDecimal money) {
            BigDecimal gap = target(step).subtract(step.current().add(fundAdded));
            BigDecimal put = fill(step, gap, money);
            fundAdded = fundAdded.add(put);
            return put.compareTo(gap.max(BigDecimal.ZERO)) >= 0
                    ? Optional.of(money.subtract(put))
                    : Optional.empty();
        }

        private Optional<BigDecimal> fillGoal(PlanStep step, BigDecimal money) {
            BigDecimal start = step.current() == null ? BigDecimal.ZERO : step.current();
            BigDecimal added = amounts.getOrDefault(step.id(), BigDecimal.ZERO);
            BigDecimal gap = step.target().subtract(start.add(added));
            BigDecimal put = fill(step, gap, money);
            amounts.put(step.id(), added.add(put));
            return put.compareTo(gap.max(BigDecimal.ZERO)) >= 0
                    ? Optional.of(money.subtract(put))
                    : Optional.empty();
        }

        /** Puts up to {@code gap} of {@code money} toward the step; returns how much. */
        private BigDecimal fill(PlanStep step, BigDecimal gap, BigDecimal money) {
            if (gap.signum() <= 0) {
                return BigDecimal.ZERO;
            }
            BigDecimal put = money.max(BigDecimal.ZERO).min(gap);
            return put;
        }

        /**
         * All the money left goes to investments; done once they, the other livable assets, and the
         * cash the plan has put into the emergency fund reach the target (livable counts cash).
         */
        private Optional<BigDecimal> reachLivable(PlanStep step, BigDecimal money) {
            if (money.signum() > 0) {
                growing = growing.add(money);
                money = BigDecimal.ZERO;
            }
            return livable().compareTo(target(step)) >= 0 ? Optional.of(money) : Optional.empty();
        }

        /** What Diamond to Legend count: investments, the other livable assets, and that cash. */
        BigDecimal livable() {
            return growing.add(in.otherLivable()).add(fundAdded);
        }
    }

    /** One rank's own estimate before stacking. */
    private static OwnProjection own(
            Rank rank,
            List<PlanStep> steps,
            Map<String, StepDate> dates,
            Map<Rank, Outcome> todayOutcomes,
            boolean freeKnown) {
        if (todayOutcomes.get(rank) == Outcome.MET) {
            return OwnProjection.reached();
        }
        List<StepDate> mine =
                steps.stream().filter(s -> s.rank() == rank).map(s -> dates.get(s.id())).toList();
        // A failing rule with no step that could change it, or nothing to go on.
        if (mine.isEmpty() || !freeKnown) {
            return OwnProjection.unknown();
        }
        if (mine.stream().anyMatch(d -> d.outcome() == ProjectionOutcome.NO_PACE)) {
            return OwnProjection.noPace();
        }
        if (mine.stream().anyMatch(d -> d.outcome() == ProjectionOutcome.UNKNOWN)) {
            return OwnProjection.unknown();
        }
        // Every step done but the rule still fails today (a stale linked account, say): no step
        // the plan funds would change that, so there is no date.
        OptionalInt months =
                mine.stream()
                        .filter(d -> d.outcome() == ProjectionOutcome.PROJECTED)
                        .mapToInt(StepDate::months)
                        .max();
        return months.isPresent()
                ? OwnProjection.inMonths(months.getAsInt())
                : OwnProjection.unknown();
    }

    /** Until spending is under income, nothing is free for the steps after this one. */
    private static boolean blocks(PlanStep step) {
        return !step.done() && step.action().equals(PlanSteps.SPEND_LESS);
    }

    /** An action step, or one waiting on something before it has a target: it takes no money. */
    private static boolean isAction(PlanStep step) {
        return ACTIONS.contains(step.action())
                || step.lockedReason() != null
                || step.target() == null;
    }

    /**
     * The monthly rate {@code (1 + g)^(1/12) - 1}, the same formula as {@link RankProjection}'s
     * (package-private there). {@code Math.pow} on a double is fine for a growth assumption behind
     * an estimated date; it is not money math on real balances.
     */
    private static BigDecimal monthlyRate(BigDecimal annualGrowth) {
        double rate = Math.pow(1 + annualGrowth.doubleValue(), 1.0 / 12) - 1;
        return BigDecimal.valueOf(rate).setScale(10, RoundingMode.HALF_EVEN);
    }
}
