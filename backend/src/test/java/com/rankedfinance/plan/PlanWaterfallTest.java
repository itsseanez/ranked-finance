package com.rankedfinance.plan;

import static org.assertj.core.api.Assertions.assertThat;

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
}
