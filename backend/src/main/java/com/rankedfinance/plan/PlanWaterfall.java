package com.rankedfinance.plan;

import com.rankedfinance.plan.PlanSection.GoalGap;
import com.rankedfinance.plan.PlanSection.RankSection;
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
 * <p>Month 0 is now: no money flows, but a step that needs none (an investing share already met
 * last month, a fund already full) finishes then. From month 1 on, each month's free money goes to
 * the current step; whatever is left when it finishes moves on to the next step in the same month.
 * The rules are in docs/design.md, "The waterfall's assumptions".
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
     * @param investingMetLastMonth whether last month already invested the share Platinum asks for
     * @param annualGrowth the stored after-inflation growth rate, such as 0.07
     * @param investedShare the share of income Platinum asks to invest, such as 0.15
     */
    public record WaterfallInputs(
            Optional<FreeMoney> free,
            BigDecimal growingAssets,
            BigDecimal otherLivable,
            BigDecimal monthlyContributions,
            boolean investingMetLastMonth,
            BigDecimal annualGrowth,
            BigDecimal investedShare) {}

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
        List<PlanStep> steps = new ArrayList<>();
        for (PlanSection section : layout.route()) {
            switch (section) {
                case RankSection rank -> steps.addAll(rank.steps());
                case GoalGap gap -> steps.addAll(gap.goals());
            }
        }
        Map<String, StepDate> dates =
                in.free().isPresent() ? simulate(steps, in, in.free().get()) : unknown(steps);

        Map<Rank, OwnProjection> own = new EnumMap<>(Rank.class);
        for (Rank rank : Rank.values()) {
            own.put(rank, own(rank, steps, dates, todayOutcomes, in.free().isPresent()));
        }
        return new WaterfallResult(dates, RankProjection.stack(own, today));
    }

    /** With free money unknown, nothing that needs money has a date. */
    private static Map<String, StepDate> unknown(List<PlanStep> steps) {
        Map<String, StepDate> dates = new LinkedHashMap<>();
        for (PlanStep step : steps) {
            dates.put(
                    step.id(),
                    step.done()
                            ? new StepDate(ProjectionOutcome.REACHED, null, null)
                            : new StepDate(ProjectionOutcome.UNKNOWN, null, null));
        }
        return dates;
    }

    private static Map<String, StepDate> simulate(
            List<PlanStep> steps, WaterfallInputs in, FreeMoney freeMoney) {
        Sim sim = new Sim(in);
        // A done investing step means the share is already being invested: hold it back too.
        if (steps.stream().anyMatch(s -> s.done() && s.action().equals("invest_share"))) {
            sim.investingDone = true;
        }
        BigDecimal free = freeMoney.free();
        // The investing share comes out of free money; it can't be more than there is.
        BigDecimal reserve =
                in.investedShare()
                        .multiply(freeMoney.income())
                        .setScale(2, RoundingMode.HALF_UP)
                        .min(free.max(BigDecimal.ZERO))
                        .max(BigDecimal.ZERO);
        BigDecimal growth = BigDecimal.ONE.add(monthlyRate(in.annualGrowth()));
        // Spending more than you bring in: nothing moves after today.
        int lastMonth = free.signum() < 0 ? 0 : MAX_MONTHS;

        Map<String, Integer> finished = new HashMap<>();
        int next = 0;
        for (int month = 0; month <= lastMonth && next < steps.size(); month++) {
            BigDecimal money = BigDecimal.ZERO;
            if (month > 0) {
                BigDecimal reserved = sim.investingDone ? reserve : BigDecimal.ZERO;
                money = free.subtract(reserved).max(BigDecimal.ZERO);
                sim.growing =
                        sim.growing
                                .multiply(growth, MathContext.DECIMAL64)
                                .add(in.monthlyContributions())
                                .add(reserved);
            }
            while (next < steps.size()) {
                PlanStep step = steps.get(next);
                if (!step.done() && !isAction(step)) {
                    Optional<BigDecimal> left = sim.advance(step, month, money);
                    if (left.isEmpty()) {
                        break;
                    }
                    money = left.get();
                    finished.put(step.id(), month);
                }
                next++;
            }
        }

        Map<String, StepDate> dates = new LinkedHashMap<>();
        // Once a money step never finishes, everything after it is not at your pace, action
        // steps included.
        boolean stuck = false;
        for (PlanStep step : steps) {
            BigDecimal amount = sim.firstAmount.get(step.id());
            StepDate date;
            if (step.done()) {
                date = new StepDate(ProjectionOutcome.REACHED, null, null);
            } else if (isAction(step)) {
                date =
                        new StepDate(
                                stuck ? ProjectionOutcome.NO_PACE : ProjectionOutcome.UNKNOWN,
                                null,
                                null);
            } else if (finished.containsKey(step.id())) {
                date = new StepDate(ProjectionOutcome.PROJECTED, finished.get(step.id()), amount);
            } else {
                stuck = true;
                date = new StepDate(ProjectionOutcome.NO_PACE, null, amount);
            }
            dates.put(step.id(), date);
        }
        return dates;
    }

    /** The running state of the simulation. */
    private static final class Sim {
        private final WaterfallInputs in;

        /** Money the plan has put into the emergency fund so far: every fund step shares it. */
        private BigDecimal fundAdded = BigDecimal.ZERO;

        /** A debt's balance, or the money put toward a goal, once the step has been current. */
        private final Map<String, BigDecimal> amounts = new HashMap<>();

        private final Map<String, BigDecimal> firstAmount = new HashMap<>();
        private BigDecimal growing;
        private boolean investingDone;

        Sim(WaterfallInputs in) {
            this.in = in;
            this.growing = in.growingAssets();
            // Already investing the share (last month met it, or Platinum is reached): it is held
            // back from month 1.
            this.investingDone = in.investingMetLastMonth();
        }

        /**
         * One month's turn for the current step. Returns the money left when the step finishes this
         * month, or empty when it is still unfinished (and has taken everything it could).
         */
        Optional<BigDecimal> advance(PlanStep step, int month, BigDecimal money) {
            return switch (step.action()) {
                case "pay_off_debt" -> payDebt(step, month, money);
                case "invest_share" -> invest(month, money);
                case "reach_livable" -> reachLivable(step, money);
                default ->
                        FUND.contains(step.action())
                                ? fillFund(step, money)
                                : fillGoal(step, money);
            };
        }

        /**
         * The current debt gains a month's interest, then takes the payment. With no money this
         * month it waits, so a step that becomes current with nothing left starts next month.
         */
        private Optional<BigDecimal> payDebt(PlanStep step, int month, BigDecimal money) {
            BigDecimal balance = amounts.getOrDefault(step.id(), step.current());
            if (balance.signum() <= 0) {
                return Optional.of(money);
            }
            if (month == 0 || money.signum() <= 0) {
                return Optional.empty();
            }
            BigDecimal apr = step.apr() == null ? BigDecimal.ZERO : step.apr();
            BigDecimal rate = apr.divide(TWELVE_HUNDRED, MathContext.DECIMAL64);
            balance =
                    balance.multiply(BigDecimal.ONE.add(rate), MathContext.DECIMAL64)
                            .setScale(2, RoundingMode.HALF_UP);
            BigDecimal payment = money.min(balance);
            paid(step, payment);
            balance = balance.subtract(payment);
            amounts.put(step.id(), balance);
            return balance.signum() <= 0 ? Optional.of(money.subtract(payment)) : Optional.empty();
        }

        /** Done the month its turn comes; at month 0 only if last month already met the share. */
        private Optional<BigDecimal> invest(int month, BigDecimal money) {
            if (month == 0 && !in.investingMetLastMonth()) {
                return Optional.empty();
            }
            investingDone = true;
            return Optional.of(money);
        }

        /** Every emergency-fund step fills the same account: each starts where the last left it. */
        private Optional<BigDecimal> fillFund(PlanStep step, BigDecimal money) {
            BigDecimal gap = step.target().subtract(step.current().add(fundAdded));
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
            paid(step, put);
            return put;
        }

        /**
         * All the money left goes to investments; done once they, the other livable assets, and the
         * cash the plan has put into the emergency fund reach the target (livable counts cash).
         */
        private Optional<BigDecimal> reachLivable(PlanStep step, BigDecimal money) {
            if (money.signum() > 0) {
                paid(step, money);
                growing = growing.add(money);
                money = BigDecimal.ZERO;
            }
            return growing.add(in.otherLivable()).add(fundAdded).compareTo(step.target()) >= 0
                    ? Optional.of(money)
                    : Optional.empty();
        }

        private void paid(PlanStep step, BigDecimal amount) {
            if (amount.signum() > 0) {
                firstAmount.putIfAbsent(step.id(), amount);
            }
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

    /** An action step, or one waiting on something before it has a target: it takes no money. */
    private static boolean isAction(PlanStep step) {
        return ACTIONS.contains(step.action())
                || step.lockedReason() != null
                || (!step.action().equals("invest_share") && step.target() == null);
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
