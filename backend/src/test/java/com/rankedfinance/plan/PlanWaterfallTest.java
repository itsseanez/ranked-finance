package com.rankedfinance.plan;

import static com.rankedfinance.plan.PlanRoutes.change;
import static org.assertj.core.api.Assertions.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.assertj.core.api.InstanceOfAssertFactories.BIG_DECIMAL;

import com.rankedfinance.plan.LifeEvents.CostChange;
import com.rankedfinance.plan.PlanSection.GoalGap;
import com.rankedfinance.plan.PlanSection.RankSection;
import com.rankedfinance.plan.PlanWaterfall.WaterfallInputs;
import com.rankedfinance.plan.WaterfallResult.StepDate;
import com.rankedfinance.ranks.Outcome;
import com.rankedfinance.ranks.Projection;
import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlanWaterfallTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    // --- steps ---

    private static BigDecimal d(String s) {
        return s == null ? null : new BigDecimal(s);
    }

    private static PlanStep step(
            String id,
            Rank rank,
            String action,
            String current,
            String target,
            String apr,
            String lockedReason) {
        // Done as PlanSteps decides it: a debt at 0, anything else at its target.
        boolean isDebt = action.equals("pay_off_debt") || action.equals("enter_apr");
        boolean done =
                isDebt
                        ? d(current).signum() <= 0
                        : current != null && target != null && d(current).compareTo(d(target)) >= 0;
        return new PlanStep(
                id,
                rank,
                action,
                0,
                0,
                null,
                d(current),
                d(target),
                d(apr),
                lockedReason,
                null,
                null,
                done,
                null,
                null,
                null,
                null,
                null);
    }

    private static PlanStep fund(Rank rank, String current, String target) {
        return step(
                rank.key() + ":save_emergency_fund",
                rank,
                "save_emergency_fund",
                current,
                target,
                null,
                null);
    }

    private static PlanStep debt(Rank rank, String name, String balance, String apr) {
        return step(
                rank.key() + ":pay_off_debt:" + name,
                rank,
                "pay_off_debt",
                balance,
                "0.00",
                apr,
                null);
    }

    private static PlanStep enterApr(String name) {
        return step(
                "silver:enter_apr:" + name, Rank.SILVER, "enter_apr", "500.00", "0.00", null, null);
    }

    private static PlanStep livable(Rank rank, String current, String target) {
        return step(
                rank.key() + ":reach_livable", rank, "reach_livable", current, target, null, null);
    }

    private static PlanStep goal(String name, String amount) {
        return step(name, null, "goal", null, amount, null, null);
    }

    private static RankSection section(Rank rank, PlanStep... steps) {
        return new RankSection(rank, List.of(steps));
    }

    private static GoalGap gap(Rank afterRank, PlanStep... goals) {
        return new GoalGap(afterRank, List.of(goals));
    }

    /** A layout whose reached ranks are every rank below the first section's rank. */
    private static PlanLayout layout(PlanSection... route) {
        return new PlanLayout(List.of(), List.of(), List.of(route));
    }

    /** Every rank up to and including {@code highest} met today; the rest failed. */
    private static Map<Rank, Outcome> metThrough(Rank highest) {
        Map<Rank, Outcome> outcomes = new EnumMap<>(Rank.class);
        for (Rank rank : Rank.values()) {
            outcomes.put(
                    rank,
                    highest != null && rank.compareTo(highest) <= 0 ? Outcome.MET : Outcome.FAILED);
        }
        return outcomes;
    }

    // --- inputs ---

    private static WaterfallInputs free(String free) {
        return free(free, "5000.00");
    }

    private static WaterfallInputs free(String free, String income) {
        BigDecimal in = d(income);
        BigDecimal f = d(free);
        return new WaterfallInputs(
                Optional.of(new FreeMoney(in, in.subtract(f), f, 12)),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                d("0.07"));
    }

    private static WaterfallResult run(
            PlanLayout layout, Map<Rank, Outcome> today, WaterfallInputs in) {
        return PlanWaterfall.run(layout, today, in, TODAY);
    }

    // --- tests ---

    @Test
    void emergencyFundFillsAtFreeMoney() {
        PlanStep gold = fund(Rank.GOLD, "8200.00", "10000.00");

        var result =
                run(layout(section(Rank.GOLD, gold)), metThrough(Rank.SILVER), free("1000.00"));

        assertThat(result.steps().get(gold.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 2));
        assertThat(result.ranks().get(Rank.GOLD))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(2)));
        assertThat(result.ranks().get(Rank.SILVER).outcome()).isEqualTo(ProjectionOutcome.REACHED);
    }

    @Test
    void emergencyFundStepsShareOneFund() {
        // Bronze and Gold fill the same account: Gold starts where Bronze left it.
        PlanStep bronze = fund(Rank.BRONZE, "400.00", "1000.00");
        PlanStep gold = fund(Rank.GOLD, "400.00", "6900.00");

        var result =
                run(
                        layout(
                                section(Rank.BRONZE, bronze),
                                section(Rank.SILVER),
                                section(Rank.GOLD, gold)),
                        metThrough(Rank.IRON),
                        free("1000.00"));

        assertThat(result.steps().get(bronze.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 1));
        // 400 + 600 + 400 = 1,400 after month 1; 5,500 more takes until month 7.
        assertThat(result.steps().get(gold.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 7));
    }

    @Test
    void leftoverRollsToTheNextStepInTheSameMonth() {
        PlanStep fund = fund(Rank.BRONZE, "500.00", "1000.00");
        PlanStep trip = goal("Trip", "1400.00");

        var result =
                run(
                        layout(section(Rank.BRONZE, fund), gap(Rank.BRONZE, trip)),
                        metThrough(Rank.IRON),
                        free("1900.00"));

        // The fund takes 500 of month 1's 1,900; the other 1,400 finishes the goal that month.
        assertThat(result.steps().get(fund.id()).months()).isEqualTo(1);
        assertThat(result.steps().get(trip.id()).months()).isEqualTo(1);
    }

    @Test
    void aDebtAccruesInterestWhileItIsCurrent() {
        // By hand, interest rounded to cents each month, then 300 off:
        // 1,557.99 → 1,257.99 → 989.43 → 714.16 → 432.01 → 142.81 → paid in month 6.
        PlanStep card = debt(Rank.SILVER, "card", "1520.00", "29.99");

        var result =
                run(layout(section(Rank.SILVER, card)), metThrough(Rank.BRONZE), free("300.00"));

        assertThat(result.steps().get(card.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 6));
    }

    @Test
    void aDebtWaitsAtItsBalanceUntilItsTurn() {
        // The fund takes months 1–6. Starting at 1,900 in month 7, the card is paid in month 8;
        // had it grown at 2% a month while waiting, it would take until month 9.
        PlanStep fund = fund(Rank.BRONZE, "0.00", "6000.00");
        PlanStep card = debt(Rank.SILVER, "card", "1900.00", "24");

        var result =
                run(
                        layout(section(Rank.BRONZE, fund), section(Rank.SILVER, card)),
                        metThrough(Rank.IRON),
                        free("1000.00"));

        assertThat(result.steps().get(fund.id()).months()).isEqualTo(6);
        assertThat(result.steps().get(card.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 8));
    }

    @Test
    void interestFasterThanPaymentIsNoPace() {
        PlanStep card = debt(Rank.SILVER, "card", "20000.00", "29.99");
        PlanStep gold = fund(Rank.GOLD, "1000.00", "9000.00");
        PlanStep wedding = goal(UUID.randomUUID().toString(), "5000.00");
        PlanStep noApr = enterApr("loan");

        var result =
                run(
                        layout(
                                section(Rank.SILVER, card, noApr),
                                section(Rank.GOLD, gold),
                                gap(Rank.GOLD, wedding)),
                        metThrough(Rank.BRONZE),
                        free("300.00"));

        assertThat(result.steps().get(card.id()).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        assertThat(result.steps().get(gold.id()).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        assertThat(result.steps().get(wedding.id()).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        // An action step after it is not at your pace either.
        assertThat(result.steps().get(noApr.id()).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        for (Rank rank : List.of(Rank.SILVER, Rank.GOLD, Rank.PLATINUM, Rank.LEGEND)) {
            assertThat(result.ranks().get(rank).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        }
    }

    @Test
    void noFreeMoneyMeansNoPace() {
        PlanStep fund = fund(Rank.BRONZE, "200.00", "1000.00");
        PlanStep card = debt(Rank.SILVER, "card", "900.00", "22");
        PlanStep diamond = livable(Rank.DIAMOND, "50000.00", "60000.00");
        WaterfallInputs in =
                new WaterfallInputs(
                        free("-200.00").free(),
                        d("50000.00"),
                        BigDecimal.ZERO,
                        d("500.00"),
                        d("0.07"));

        var result =
                run(
                        layout(
                                section(Rank.BRONZE, fund),
                                section(Rank.SILVER, card),
                                section(Rank.GOLD),
                                section(Rank.PLATINUM),
                                section(Rank.DIAMOND, diamond)),
                        metThrough(Rank.IRON),
                        in);

        for (PlanStep step : List.of(fund, card, diamond)) {
            assertThat(result.steps().get(step.id()).outcome())
                    .isEqualTo(ProjectionOutcome.NO_PACE);
        }
        assertThat(result.ranks().get(Rank.IRON).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        for (Rank rank : Rank.values()) {
            if (rank == Rank.IRON) {
                continue;
            }
            Projection projection = result.ranks().get(rank);
            assertThat(projection.outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
            assertThat(projection.projectedOn()).isNull();
        }
    }

    @Test
    void unknownFreeMoneyMeansUnknown() {
        PlanStep gold = fund(Rank.GOLD, "1000.00", "9000.00");
        WaterfallInputs in =
                new WaterfallInputs(
                        Optional.empty(),
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        d("0.07"));

        var result = run(layout(section(Rank.GOLD, gold)), metThrough(Rank.SILVER), in);

        assertThat(result.steps().get(gold.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.UNKNOWN, null));
        assertThat(result.ranks().get(Rank.SILVER).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        assertThat(result.ranks().get(Rank.GOLD).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
        assertThat(result.ranks().get(Rank.LEGEND).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
    }

    @Test
    void anActionStepMakesItsRankUnknown() {
        PlanStep trip = goal(UUID.randomUUID().toString(), "2000.00");
        PlanStep card = debt(Rank.SILVER, "card", "1000.00", "24");
        PlanStep noApr = enterApr("loan");
        PlanStep gold = fund(Rank.GOLD, "1000.00", "3000.00");

        var result =
                run(
                        layout(
                                gap(Rank.BRONZE, trip),
                                section(Rank.SILVER, card, noApr),
                                section(Rank.GOLD, gold)),
                        metThrough(Rank.BRONZE),
                        free("1000.00"));

        assertThat(result.steps().get(trip.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 2));
        assertThat(result.steps().get(noApr.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.UNKNOWN, null));
        // The action step takes no money: the steps around it still get dates.
        assertThat(result.steps().get(card.id()).outcome()).isEqualTo(ProjectionOutcome.PROJECTED);
        assertThat(result.steps().get(gold.id()).outcome()).isEqualTo(ProjectionOutcome.PROJECTED);
        assertThat(result.ranks().get(Rank.SILVER).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
        assertThat(result.ranks().get(Rank.GOLD).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
        assertThat(result.ranks().get(Rank.LEGEND).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
    }

    @Test
    void withPlatinumReachedNothingIsHeldBack() {
        // Platinum has no investing rule: all 1,000 a month goes to the goal.
        PlanStep car = goal(UUID.randomUUID().toString(), "500.00");

        var result =
                run(layout(gap(Rank.PLATINUM, car)), metThrough(Rank.PLATINUM), free("1000.00"));

        assertThat(result.steps().get(car.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 1));
    }

    @Test
    void nothingIsReservedAfterPlatinum() {
        // A 3,000 loan at 0% takes months 1 to 3 at 1,000 a month; then all 1,000 a month goes to
        // Diamond's 5,000 (no growth): month 8.
        PlanStep loan = debt(Rank.PLATINUM, "auto", "3000.00", "0.000");
        PlanStep diamond = livable(Rank.DIAMOND, "0.00", "5000.00");
        WaterfallInputs in =
                new WaterfallInputs(
                        free("1000.00", "5000.00").free(),
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO);

        var result =
                run(
                        layout(section(Rank.PLATINUM, loan), section(Rank.DIAMOND, diamond)),
                        metThrough(Rank.GOLD),
                        in);

        assertThat(result.steps().get(loan.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 3));
        assertThat(result.steps().get(diamond.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 8));
    }

    @Test
    void growthAloneCanReachDiamond() {
        PlanStep diamond = livable(Rank.DIAMOND, "100000.00", "110000.00");
        WaterfallInputs in =
                new WaterfallInputs(
                        free("0.00").free(),
                        d("100000.00"),
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        d("0.07"));

        var result = run(layout(section(Rank.DIAMOND, diamond)), metThrough(Rank.PLATINUM), in);

        StepDate date = result.steps().get(diamond.id());
        assertThat(date.outcome()).isEqualTo(ProjectionOutcome.PROJECTED);
        assertThat(date.months()).isBetween(16, 18);
        assertThat(result.ranks().get(Rank.DIAMOND).projectedOn())
                .isEqualTo(TODAY.plusMonths(date.months()));
    }

    @Test
    void livableTakesAllTheMoneyLeftWhenItsTurnComes() {
        // No growth: 1,000 a month into investments plus 200 of payroll contributions, and 5,000
        // of other livable assets, reaches 11,000 in month 5.
        PlanStep diamond = livable(Rank.DIAMOND, "0.00", "11000.00");
        WaterfallInputs in =
                new WaterfallInputs(
                        free("1000.00").free(),
                        BigDecimal.ZERO,
                        d("5000.00"),
                        d("200.00"),
                        BigDecimal.ZERO);

        var result = run(layout(section(Rank.DIAMOND, diamond)), metThrough(Rank.PLATINUM), in);

        assertThat(result.steps().get(diamond.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 5));
    }

    @Test
    void cashThePlanAddsToTheFundCountsTowardLivable() {
        // No growth: Gold's fund takes 1,000 a month for 3 months. Livable counts cash, so those
        // 3,000 count toward Diamond's 10,000 and the other 7,000 take until month 10.
        PlanStep gold = fund(Rank.GOLD, "0.00", "3000.00");
        PlanStep diamond = livable(Rank.DIAMOND, "0.00", "10000.00");
        WaterfallInputs in =
                new WaterfallInputs(
                        free("1000.00").free(),
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO);

        var result =
                run(
                        layout(section(Rank.GOLD, gold), section(Rank.DIAMOND, diamond)),
                        metThrough(Rank.SILVER),
                        in);

        assertThat(result.steps().get(gold.id()).months()).isEqualTo(3);
        assertThat(result.steps().get(diamond.id()).months()).isEqualTo(10);
    }

    @Test
    void aRankWithEveryStepDoneButItsRuleFailingIsUnknown() {
        // Gold's fund is full, but the rule fails today (a stale linked account, say): the plan
        // can't say when it is met again, so it gives no date rather than today's.
        PlanStep gold = fund(Rank.GOLD, "5000.00", "3000.00");

        var result =
                run(layout(section(Rank.GOLD, gold)), metThrough(Rank.SILVER), free("1000.00"));

        assertThat(result.ranks().get(Rank.GOLD).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
    }

    @Test
    void aGoalDelaysTheRanksAfterIt() {
        PlanStep loan = debt(Rank.PLATINUM, "loan", "3000.00", "0");
        PlanStep move = goal(UUID.randomUUID().toString(), "6000.00");

        var without =
                run(layout(section(Rank.PLATINUM, loan)), metThrough(Rank.GOLD), free("1000.00"));
        var with =
                run(
                        layout(gap(Rank.GOLD, move), section(Rank.PLATINUM, loan)),
                        metThrough(Rank.GOLD),
                        free("1000.00"));

        assertThat(without.ranks().get(Rank.PLATINUM).projectedOn()).isEqualTo(TODAY.plusMonths(3));
        assertThat(with.ranks().get(Rank.PLATINUM).projectedOn()).isEqualTo(TODAY.plusMonths(9));
    }

    @Test
    void ranksStackThroughRankProjection() {
        PlanStep gold = fund(Rank.GOLD, "1000.00", "4000.00");
        Map<Rank, Outcome> today = metThrough(Rank.SILVER);
        today.put(Rank.PLATINUM, Outcome.MET);
        today.put(Rank.DIAMOND, Outcome.MET);

        var result =
                run(
                        layout(
                                section(Rank.GOLD, gold),
                                section(Rank.PLATINUM),
                                section(Rank.DIAMOND),
                                section(Rank.MASTER)),
                        today,
                        free("1000.00"));

        assertThat(result.ranks().get(Rank.GOLD))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(3)));
        assertThat(result.ranks().get(Rank.DIAMOND))
                .isEqualTo(
                        new Projection(
                                ProjectionOutcome.PROJECTED, TODAY.plusMonths(3), Rank.GOLD));
        // Master's own rule fails and it has no step that could change that.
        assertThat(result.ranks().get(Rank.MASTER).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
    }

    @Test
    void doneStepsAreReachedAndTakeNoMoney() {
        PlanStep covered =
                new PlanStep(
                        "platinum:covered:x",
                        Rank.PLATINUM,
                        "covered",
                        0,
                        0,
                        null,
                        d("4000.00"),
                        d("0.00"),
                        d("3"),
                        null,
                        null,
                        null,
                        true,
                        null,
                        null,
                        null,
                        null,
                        null);
        PlanStep car = goal(UUID.randomUUID().toString(), "1000.00");

        var result =
                run(
                        layout(section(Rank.PLATINUM, covered), gap(Rank.PLATINUM, car)),
                        metThrough(Rank.GOLD),
                        free("1000.00"));

        assertThat(result.steps().get(covered.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.REACHED, null));
        assertThat(result.steps().get(car.id()).months()).isEqualTo(1);
    }

    @Test
    void everyStepGetsADate() {
        List<PlanStep> steps = new ArrayList<>();
        steps.add(fund(Rank.BRONZE, "0.00", "1000.00"));
        steps.add(debt(Rank.SILVER, "card", "800.00", "20"));

        var result =
                run(
                        layout(
                                section(Rank.BRONZE, steps.get(0)),
                                section(Rank.SILVER, steps.get(1))),
                        metThrough(Rank.IRON),
                        free("1000.00"));

        assertThat(result.steps().keySet())
                .containsExactlyInAnyOrderElementsOf(steps.stream().map(PlanStep::id).toList());
        assertThat(result.ranks()).hasSize(Rank.values().length);
    }

    // --- spending more than comes in ---

    @Test
    void nothingMovesPastSpendingLess() {
        PlanStep covered = PlanRoutes.done(Rank.PLATINUM, "covered");
        PlanStep trip = goal("trip", "100.00");
        PlanStep noApr = enterApr("loan");
        PlanStep gold = fund(Rank.GOLD, "1000.00", "3000.00");
        PlanStep diamond = livable(Rank.DIAMOND, "0.00", "5000.00");
        PlanLayout layout =
                layout(
                        PlanRoutes.cashFlow(),
                        gap(Rank.BRONZE, trip),
                        section(Rank.SILVER, noApr),
                        section(Rank.GOLD, gold),
                        section(Rank.PLATINUM, covered),
                        section(Rank.DIAMOND, diamond));

        // The average over the year still leaves 1,000.00 a month; the plan doesn't use it.
        var result = run(layout, metThrough(Rank.BRONZE), free("1000.00"));

        assertThat(result.steps().get("cash_flow:spend_less_than_income"))
                .isEqualTo(new StepDate(ProjectionOutcome.UNKNOWN, null));
        for (PlanStep step : List.of(trip, noApr, gold, diamond)) {
            assertThat(result.steps().get(step.id()))
                    .isEqualTo(new StepDate(ProjectionOutcome.NO_PACE, null));
        }
        assertThat(result.steps().get(covered.id()).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        assertThat(result.ranks().get(Rank.BRONZE).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        for (Rank rank : List.of(Rank.SILVER, Rank.GOLD, Rank.DIAMOND)) {
            assertThat(result.ranks().get(rank).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        }
    }

    @Test
    void spendingLessLeavesNoFinishTimesEvenWithALumpSum() {
        PlanLayout layout = layout(PlanRoutes.cashFlow(), gap(Rank.SILVER, goal("trip", "100.00")));

        assertThat(PlanWaterfall.finishTimes(layout, free("1000.00"), d("5000.00"))).isEmpty();
    }

    // --- what a goal holds by a month ---

    /**
     * 600.00 a month. The card is 1,010.00 then 410.00 left after month 1, and 414.10 finishes it
     * in month 2, leaving 185.90 for the fund. Month 3 puts 314.10 in the fund and 285.90 in the
     * goal, and every month after puts 600.00 in the goal, which starts at 200.00.
     */
    private static final PlanLayout CARD_FUND_TRIP =
            layout(
                    section(Rank.SILVER, debt(Rank.SILVER, "card", "1000.00", "12")),
                    section(Rank.GOLD, fund(Rank.GOLD, "0.00", "500.00")),
                    gap(Rank.GOLD, step("trip", null, "goal", "200.00", "5000.00", null, null)));

    private static BigDecimal tripBy(int months, String free) {
        return PlanWaterfall.goalAmountByMonth(CARD_FUND_TRIP, free(free), "trip", months);
    }

    @Test
    void aGoalHoldsWhatReachesItAfterTheStepsAhead() {
        assertThat(tripBy(0, "600.00")).isEqualTo(d("200.00"));
        assertThat(tripBy(2, "600.00")).isEqualTo(d("200.00"));
        // 485.90 and 1,085.90, in whole dollars.
        assertThat(tripBy(3, "600.00")).isEqualTo(d("485.00"));
        assertThat(tripBy(4, "600.00")).isEqualTo(d("1085.00"));
        // 200 + 285.90 + 600 a month passes 5,000 in month 11, and it takes no more than that.
        assertThat(tripBy(10, "600.00")).isEqualTo(d("4685.00"));
        assertThat(tripBy(11, "600.00")).isEqualTo(d("5000.00"));
        assertThat(tripBy(40, "600.00")).isEqualTo(d("5000.00"));
    }

    @Test
    void aGoalHoldsWhatItStartedWithWhenNothingReachesIt() {
        assertThat(tripBy(24, "-50.00")).isEqualTo(d("200.00"));
        assertThat(tripBy(24, "0.00")).isEqualTo(d("200.00"));
        PlanLayout blocked =
                layout(
                        PlanRoutes.cashFlow(),
                        gap(null, step("trip", null, "goal", "200.99", "5000.00", null, null)));
        assertThat(PlanWaterfall.goalAmountByMonth(blocked, free("600.00"), "trip", 24))
                .isEqualTo(d("200.00"));
        PlanLayout overdrawn =
                layout(gap(null, step("trip", null, "goal", "-80.00", "5000.00", null, null)));
        assertThat(PlanWaterfall.goalAmountByMonth(overdrawn, free("600.00"), "trip", 0))
                .isEqualTo(d("0.00"));
    }

    @Test
    void whenAGoalFinishesMatchesTheWholePlansDate() {
        for (String free : List.of("0.00", "9.00", "450.00", "600.00", "5900.00")) {
            StepDate date =
                    run(CARD_FUND_TRIP, metThrough(Rank.BRONZE), free(free)).steps().get("trip");
            int month = date.months() == null ? 600 : date.months();

            assertThat(PlanWaterfall.finishMonth(CARD_FUND_TRIP, free(free), "trip", month))
                    .isEqualTo(date.months() == null ? OptionalInt.empty() : OptionalInt.of(month));
            assertThat(PlanWaterfall.finishMonth(CARD_FUND_TRIP, free(free), "trip", month - 1))
                    .isEmpty();
        }
    }

    // --- life events ---

    /** 5,000.00 comes in, {@code free} is left, and nothing grows. */
    private static WaterfallInputs flat(String free, CostChange... changes) {
        return PlanRoutes.with(PlanRoutes.invested(free, "0.00", "0"), changes);
    }

    private static Integer months(PlanStep step, Rank metThrough, WaterfallInputs in) {
        PlanSection section = step.rank() == null ? gap(null, step) : section(step.rank(), step);
        return run(layout(section), metThrough(metThrough), in).steps().get(step.id()).months();
    }

    @Test
    void aCostChangeCountsFromItsMonthOn() {
        PlanStep trip = goal("trip", "4000.00");

        assertThat(months(trip, Rank.IRON, flat("1000.00"))).isEqualTo(4);
        // 2,000 by month 2, then 400 a month: five more.
        assertThat(months(trip, Rank.IRON, flat("1000.00", change(3, "600.00")))).isEqualTo(7);
        assertThat(months(trip, Rank.IRON, flat("1000.00", change(1, "600.00")))).isEqualTo(10);
        // A change after the goal finishes moves nothing.
        assertThat(months(trip, Rank.IRON, flat("1000.00", change(5, "600.00")))).isEqualTo(4);
        // 1,000, then 1,500 with less to spend: 4,000 in month 3.
        assertThat(months(trip, Rank.IRON, flat("1000.00", change(2, "-500.00")))).isEqualTo(3);
        // They add up: 1,000 + 400 + 400, then 900 a month.
        assertThat(
                        months(
                                trip,
                                Rank.IRON,
                                flat("1000.00", change(2, "600.00"), change(4, "-500.00"))))
                .isEqualTo(6);
    }

    @Test
    void aCostThatEndsCanStartAPlanSpendingMoreThanComesIn() {
        PlanStep trip = goal("trip", "1000.00");

        // 200 short for three months, then 500 free.
        assertThat(months(trip, Rank.IRON, flat("-200.00", change(4, "-700.00")))).isEqualTo(5);
        // Not enough to end the shortfall, or a cost that only grows: still no pace.
        for (CostChange change : List.of(change(4, "-100.00"), change(4, "700.00"))) {
            var result = run(layout(gap(null, trip)), metThrough(Rank.IRON), flat("-200", change));
            assertThat(result.steps().get(trip.id()).outcome())
                    .isEqualTo(ProjectionOutcome.NO_PACE);
        }
    }

    @Test
    void aCostThatPassesIncomeStopsThePlanFromThen() {
        PlanStep trip = goal(UUID.randomUUID().toString(), "1500.00");
        PlanLayout layout = layout(gap(null, trip));
        WaterfallInputs in = flat("500.00", change(3, "800.00"));

        assertThat(run(layout, metThrough(Rank.IRON), in).steps().get(trip.id()).outcome())
                .isEqualTo(ProjectionOutcome.NO_PACE);
        assertThat(PlanWaterfall.goalAmountByMonth(layout, in, trip.id(), 12))
                .isEqualTo(d("1000.00"));
    }

    @Test
    void investmentsWaitWhileMoreGoesOutThanComesIn() {
        // 700 less a month takes 8,400 off a year of spending: 10,400 becomes 2,000. From month 4,
        // 500 free and 100 of contributions: 600, 1,200, 1,800, 2,400. Contributions counted from
        // month 1 would make it month 6.
        PlanStep diamond = livable(Rank.DIAMOND, "0.00", "10400.00");
        WaterfallInputs base = flat("-200.00");
        WaterfallInputs in =
                PlanRoutes.with(
                        new WaterfallInputs(
                                base.free(),
                                BigDecimal.ZERO,
                                BigDecimal.ZERO,
                                d("100.00"),
                                BigDecimal.ZERO),
                        change(4, "-700.00"));

        assertThat(months(diamond, Rank.PLATINUM, in)).isEqualTo(7);
    }

    @Test
    void goldAsksForThreeMonthsOfTheNewSpending() {
        PlanStep gold = fund(Rank.GOLD, "0.00", "3000.00");
        // 2,000, then the target is 4,500 at 500 a month.
        assertThat(months(gold, Rank.SILVER, flat("1000.00", change(3, "500.00")))).isEqualTo(7);
        // Finished before the change: done then.
        assertThat(months(gold, Rank.SILVER, flat("1000.00", change(4, "500.00")))).isEqualTo(3);

        PlanStep more = fund(Rank.GOLD, "0.00", "12000.00");
        // 1,000, then the target is 9,000 at 2,000 a month.
        assertThat(months(more, Rank.SILVER, flat("1000.00", change(2, "-1000.00")))).isEqualTo(5);
        // A fund already past the lower target needs no money: done in that month.
        PlanStep nearly = fund(Rank.GOLD, "9500.00", "12000.00");
        assertThat(months(nearly, Rank.SILVER, flat("1000.00", change(2, "-1000.00"))))
                .isEqualTo(2);
    }

    @Test
    void bronzeAsksForTheSameAmountWhateverIsSpent() {
        PlanStep bronze = fund(Rank.BRONZE, "0.00", "1000.00");

        assertThat(months(bronze, Rank.IRON, flat("1000.00", change(1, "500.00")))).isEqualTo(2);
    }

    @Test
    void coveringALoanMovesWithGold() {
        PlanStep cover = PlanRoutes.cover(Rank.PLATINUM, "car", "12000.00", "14000.00");

        assertThat(months(cover, Rank.GOLD, flat("1000.00"))).isEqualTo(2);
        // 16 a month less free, 48 more to reach.
        assertThat(months(cover, Rank.GOLD, flat("1000.00", change(1, "16.00")))).isEqualTo(3);
    }

    @Test
    void aCostNeverDropsBelowNothing() {
        // 4,000.00 is spent, so at most that can go: Gold's 12,000 becomes 0, and a 2,000 loan
        // still needs its 2,000 of cover. Taking off 9,000 would leave nothing to cover.
        PlanStep gold = fund(Rank.GOLD, "0.00", "12000.00");
        PlanStep cover = PlanRoutes.cover(Rank.PLATINUM, "car", "0.00", "14000.00");
        PlanStep trip = goal("trip", "8000.00");
        WaterfallInputs in = flat("1000.00", change(1, "-9000.00"));

        var result =
                run(
                        layout(
                                section(Rank.GOLD, gold),
                                section(Rank.PLATINUM, cover),
                                gap(Rank.PLATINUM, trip)),
                        metThrough(Rank.SILVER),
                        in);

        assertThat(result.steps().get(gold.id()).months()).isEqualTo(1);
        assertThat(PlanWaterfall.finishTimes(layout(section(Rank.PLATINUM, cover)), in, d("0")))
                .extractingByKey(cover.id(), as(BIG_DECIMAL))
                .isEqualByComparingTo("0.4");
        // 5,000 a month at most, never more than comes in: 10,000 in two months.
        assertThat(result.steps().get(trip.id()).months()).isEqualTo(2);
    }

    @Test
    void diamondToLegendAskForTheirYearsOfTheNewSpending() {
        // A year of 100 more is 1,200, and there is 900 a month: 13,200 in 15 months.
        assertThat(
                        months(
                                livable(Rank.DIAMOND, "0.00", "12000.00"),
                                Rank.PLATINUM,
                                flat("1000.00", change(1, "100.00"))))
                .isEqualTo(15);
        // 25 years of 10 more is 3,000: 15,000 at 990 a month.
        assertThat(
                        months(
                                livable(Rank.LEGEND, "0.00", "12000.00"),
                                Rank.GRANDMASTER,
                                flat("1000.00", change(1, "10.00"))))
                .isEqualTo(16);
    }

    @Test
    void theTargetsMoveByTheStoredRules() {
        WaterfallInputs base = flat("1000.00");
        WaterfallInputs in =
                new WaterfallInputs(
                        base.free(),
                        base.growingAssets(),
                        base.otherLivable(),
                        base.monthlyContributions(),
                        base.annualGrowth(),
                        List.of(change(1, "100.00")),
                        6,
                        Map.of(Rank.DIAMOND, 2));

        // 3,000 + 600 at 900, and 12,000 + 2,400 at 900.
        assertThat(months(fund(Rank.GOLD, "0.00", "3000.00"), Rank.SILVER, in)).isEqualTo(4);
        assertThat(months(livable(Rank.DIAMOND, "0.00", "12000.00"), Rank.PLATINUM, in))
                .isEqualTo(16);
        // The same rules after changing what is free: 7,200 more spending is 2 years of 300.
        assertThat(
                        months(
                                livable(Rank.DIAMOND, "0.00", "12000.00"),
                                Rank.PLATINUM,
                                in.withFree(in.free().get().earningMore(d("540.00")))))
                .isEqualTo(10);
    }

    @Test
    void anEventWithNothingToSaveNeverHoldsTheRouteUp() {
        PlanStep daycare = PlanRoutes.pureCostChange("Daycare", TODAY.plusMonths(2), "-10", false);
        PlanStep old = PlanRoutes.pureCostChange("Old", TODAY.minusYears(1), "10", true);
        PlanStep trip = goal("trip", "1000.00");
        PlanLayout layout = layout(gap(null, daycare, old, trip));

        var result = run(layout, metThrough(Rank.IRON), flat("1000.00"));

        assertThat(result.steps().get(daycare.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.UNKNOWN, null));
        assertThat(result.steps().get(old.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.REACHED, null));
        assertThat(result.steps().get(trip.id()).months()).isEqualTo(1);
        assertThat(PlanWaterfall.finishTimes(layout, flat("1000.00"), BigDecimal.ZERO))
                .containsOnlyKeys(trip.id());
    }

    @Test
    void anEventAfterAStuckStepIsNotAtNoPace() {
        PlanStep trip = goal("trip", "1000.00");
        PlanStep daycare = PlanRoutes.pureCostChange("Daycare", TODAY.plusMonths(2), "10", false);

        var result = run(layout(gap(null, trip, daycare)), metThrough(Rank.IRON), flat("0.00"));

        assertThat(result.steps().get(trip.id()).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        assertThat(result.steps().get(daycare.id()).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
    }

    @Test
    void finishTimesCountPartOfTheMonthsOwnMoney() {
        PlanStep trip = goal("trip", "1250.00");
        // 1,000, then 250 of the 500 month 2 has.
        assertThat(
                        PlanWaterfall.finishTimes(
                                        layout(gap(null, trip)),
                                        flat("1000.00", change(2, "500.00")),
                                        BigDecimal.ZERO)
                                .get(trip.id()))
                .isEqualByComparingTo("1.5");

        // 100 more a month makes 2,400 into 3,600: 1,000, 1,900, 2,800, then 800 of 900.
        PlanStep diamond = livable(Rank.DIAMOND, "0.00", "2400.00");
        assertThat(
                        PlanWaterfall.finishTimes(
                                        layout(section(Rank.DIAMOND, diamond)),
                                        flat("1000.00", change(2, "100.00")),
                                        BigDecimal.ZERO)
                                .get(diamond.id()))
                .isCloseTo(d("3.8889"), within(d("0.0001")));

        // The trip takes 250 of month 2's 500, so the card gains half a month of its 1%.
        PlanStep card = debt(Rank.SILVER, "card", "245.00", "24");
        assertThat(
                        PlanWaterfall.finishTimes(
                                        layout(gap(null, trip), section(Rank.SILVER, card)),
                                        flat("1000.00", change(2, "500.00")),
                                        BigDecimal.ZERO)
                                .get(card.id()))
                .isCloseTo(d("1.9949"), within(d("0.0001")));
    }

    @Test
    void aGoalIsDatedWithTheEventsAfterItToo() {
        // The change belongs to an event further down the route.
        PlanStep trip = goal("trip", "4000.00");
        PlanStep move = goal("move", "3000.00");
        PlanLayout layout = layout(gap(null, trip, move));
        WaterfallInputs in = flat("1000.00", change(3, "600.00"));

        assertThat(run(layout, metThrough(Rank.IRON), in).steps().get("trip").months())
                .isEqualTo(7);
        assertThat(PlanWaterfall.finishMonth(layout, in, "trip", 7)).isEqualTo(OptionalInt.of(7));
        assertThat(PlanWaterfall.finishMonth(layout, in, "trip", 6)).isEmpty();
        assertThat(PlanWaterfall.goalAmountByMonth(layout, in, "trip", 4)).isEqualTo("2800.00");
    }

    // Ranks read real numbers only: a planned cost never takes back what is done today.
    @Test
    void aStepDoneTodayStaysDoneWhateverIsComing() {
        PlanStep gold = fund(Rank.GOLD, "9000.00", "9000.00");
        PlanStep trip = goal("trip", "1000.00");

        var result =
                run(
                        layout(section(Rank.GOLD, gold), gap(Rank.GOLD, trip)),
                        metThrough(Rank.GOLD),
                        flat("1000.00", change(1, "500.00")));

        assertThat(result.steps().get(gold.id()).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        assertThat(result.ranks().get(Rank.GOLD).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        assertThat(result.steps().get("trip").months()).isEqualTo(2);
    }
}
