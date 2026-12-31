package com.rankedfinance.plan;

import com.rankedfinance.plan.LifeEvents.CostChange;
import com.rankedfinance.plan.PlanSection.CashFlowSection;
import com.rankedfinance.plan.PlanSection.GoalGap;
import com.rankedfinance.plan.PlanSection.RankSection;
import com.rankedfinance.plan.PlanWaterfall.WaterfallInputs;
import com.rankedfinance.ranks.Outcome;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Small routes and waterfall inputs for tests about what extra money does to the plan. */
final class PlanRoutes {

    private PlanRoutes() {}

    static BigDecimal d(String s) {
        return s == null ? null : new BigDecimal(s);
    }

    static PlanStep fund(Rank rank, String current, String target) {
        return step(rank, "save_emergency_fund", "", current, target, null, false);
    }

    static PlanStep cover(Rank rank, String name, String current, String target) {
        return step(rank, "build_cover", ":" + name, current, target, null, false);
    }

    static PlanStep debt(Rank rank, String name, String balance, String apr) {
        return step(rank, "pay_off_debt", ":" + name, balance, "0.00", apr, false);
    }

    static PlanStep enterApr(Rank rank, String name) {
        return step(rank, "enter_apr", ":" + name, "500.00", "0.00", null, false);
    }

    static PlanStep livable(Rank rank, String current, String target) {
        return step(rank, "reach_livable", "", current, target, null, false);
    }

    static PlanStep done(Rank rank, String name) {
        return step(rank, "pay_off_debt", ":" + name, "0.00", "0.00", null, true);
    }

    static PlanStep goal(String name, String amount) {
        return step(null, "goal", name, null, amount, null, false);
    }

    /** A goal with a real {@link PlanGoal} behind it, as the options read it. */
    static PlanStep goal(String name, String current, String amount, LocalDate targetDate) {
        PlanGoal goal = new PlanGoal(UUID.randomUUID(), name, d(amount), targetDate, null, null, 0);
        BigDecimal have = d(current);
        return goalStep(goal, have, have != null && have.compareTo(goal.targetAmount()) >= 0);
    }

    /** A life event with nothing to save for; done once its cost change has retired. */
    static PlanStep pureCostChange(String name, LocalDate date, String change, boolean done) {
        PlanGoal goal =
                new PlanGoal(
                        UUID.randomUUID(),
                        name,
                        d("0.00"),
                        date,
                        null,
                        null,
                        0,
                        LifeEventPreset.CUSTOM,
                        d(change),
                        done ? date : null);
        return goalStep(goal, null, done);
    }

    private static PlanStep goalStep(PlanGoal goal, BigDecimal have, boolean done) {
        return new PlanStep(
                goal.id().toString(),
                null,
                "goal",
                0,
                0,
                null,
                have,
                goal.targetAmount(),
                null,
                null,
                null,
                null,
                done,
                null,
                null,
                null,
                null,
                goal);
    }

    /** Spending of 3,000.00 against 2,500.00 of income in October and November. */
    static SpendingGuard overspending() {
        return new SpendingGuard(
                d("3000.00"),
                d("2500.00"),
                d("500.00"),
                List.of(YearMonth.of(2026, 10), YearMonth.of(2026, 11)),
                List.of());
    }

    static CashFlowSection cashFlow() {
        return new CashFlowSection(PlanSteps.spendLess(overspending()));
    }

    private static PlanStep step(
            Rank rank,
            String action,
            String suffix,
            String current,
            String target,
            String apr,
            boolean done) {
        return new PlanStep(
                rank == null ? suffix : rank.key() + ":" + action + suffix,
                rank,
                action,
                0,
                0,
                null,
                d(current),
                d(target),
                d(apr),
                null,
                null,
                null,
                done,
                null,
                null,
                null,
                null,
                null);
    }

    static RankSection section(Rank rank, PlanStep... steps) {
        return new RankSection(rank, List.of(steps));
    }

    static GoalGap gap(Rank afterRank, PlanStep... goals) {
        return new GoalGap(afterRank, List.of(goals));
    }

    static PlanLayout layout(PlanSection... route) {
        return new PlanLayout(List.of(), List.of(), List.of(route));
    }

    /** Every rank up to and including {@code highest} met today; the rest failed. */
    static Map<Rank, Outcome> metThrough(Rank highest) {
        Map<Rank, Outcome> outcomes = new EnumMap<>(Rank.class);
        for (Rank rank : Rank.values()) {
            outcomes.put(rank, rank.compareTo(highest) <= 0 ? Outcome.MET : Outcome.FAILED);
        }
        return outcomes;
    }

    /** Steady pay of 5,000.00 with {@code free} left over, and nothing invested. */
    static WaterfallInputs free(String free) {
        return invested(free, "0.00", "0.00");
    }

    static WaterfallInputs invested(String free, String growing, String annualGrowth) {
        BigDecimal income = d("5000.00");
        return new WaterfallInputs(
                Optional.of(new FreeMoney(income, income.subtract(d(free)), d(free), 12, true)),
                d(growing),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                d(annualGrowth));
    }

    /** A change to monthly spending that counts from {@code startMonth} on. */
    static CostChange change(int startMonth, String monthlyDelta) {
        return new CostChange("event-" + startMonth, "Event", null, d(monthlyDelta), startMonth);
    }

    /** The same inputs with these changes, on the shipped rules: 3 months, and 1 to 25 years. */
    static WaterfallInputs with(WaterfallInputs in, CostChange... changes) {
        return new WaterfallInputs(
                in.free(),
                in.growingAssets(),
                in.otherLivable(),
                in.monthlyContributions(),
                in.annualGrowth(),
                List.of(changes),
                3,
                Map.of(Rank.DIAMOND, 1, Rank.MASTER, 5, Rank.GRANDMASTER, 15, Rank.LEGEND, 25));
    }

    static WaterfallInputs unknownFree() {
        return new WaterfallInputs(
                Optional.empty(), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, d("0.07"));
    }
}
