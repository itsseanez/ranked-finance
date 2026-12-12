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

    private static PlanStep investShare() {
        return step(
                "platinum:invest_share",
                Rank.PLATINUM,
                "invest_share",
                "0.00",
                "750.00",
                null,
                null);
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
                false,
                d("0.07"),
                d("0.15"));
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
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 2, d("1000.00")));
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
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 1, d("600.00")));
        // 400 + 600 + 400 = 1,400 after month 1; 5,500 more takes until month 7.
        assertThat(result.steps().get(gold.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 7, d("400.00")));
    }

    @Test
    void leftoverRollsToTheNextStepInTheSameMonth() {
        PlanStep fund = fund(Rank.BRONZE, "500.00", "1000.00");
        PlanStep loan = debt(Rank.SILVER, "loan", "8450.00", "6.9");

        var result =
                run(
                        layout(section(Rank.BRONZE, fund), section(Rank.SILVER, loan)),
                        metThrough(Rank.IRON),
                        free("1900.00"));

        assertThat(result.steps().get(fund.id()).months()).isEqualTo(1);
        assertThat(result.steps().get(loan.id()).monthlyAmount()).isEqualByComparingTo("1400.00");
    }

    @Test
    void aDebtAccruesInterestWhileItIsCurrent() {
        // By hand, interest rounded to cents each month, then 300 off:
        // 1,557.99 → 1,257.99 → 989.43 → 714.16 → 432.01 → 142.81 → paid in month 6.
        PlanStep card = debt(Rank.SILVER, "card", "1520.00", "29.99");

        var result =
                run(layout(section(Rank.SILVER, card)), metThrough(Rank.BRONZE), free("300.00"));

        assertThat(result.steps().get(card.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 6, d("300.00")));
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
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 8, d("1000.00")));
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
                        false,
                        d("0.07"),
                        d("0.15"));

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
                        false,
                        d("0.07"),
                        d("0.15"));

        var result = run(layout(section(Rank.GOLD, gold)), metThrough(Rank.SILVER), in);

        assertThat(result.steps().get(gold.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.UNKNOWN, null, null));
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
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 2, d("1000.00")));
        assertThat(result.steps().get(noApr.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.UNKNOWN, null, null));
        // The action step takes no money: the steps around it still get dates.
        assertThat(result.steps().get(card.id()).outcome()).isEqualTo(ProjectionOutcome.PROJECTED);
        assertThat(result.steps().get(gold.id()).outcome()).isEqualTo(ProjectionOutcome.PROJECTED);
        assertThat(result.ranks().get(Rank.SILVER).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
        assertThat(result.ranks().get(Rank.GOLD).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
        assertThat(result.ranks().get(Rank.LEGEND).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
    }

    @Test
    void investingIsDoneTheMonthItsTurnComes() {
        // The fund is 2,500 short at 1,000 a month: done in month 3 with 500 left over. Investing
        // is done that same month, the 500 goes on to the goal, and from month 4 on 15% of 5,000
        // (750) is held back, leaving 250 a month.
        PlanStep platinumFund = fund(Rank.PLATINUM, "0.00", "2500.00");
        PlanStep invest = investShare();
        PlanStep car = goal(UUID.randomUUID().toString(), "1500.00");

        var result =
                run(
                        layout(
                                section(Rank.PLATINUM, platinumFund, invest),
                                gap(Rank.PLATINUM, car)),
                        metThrough(Rank.GOLD),
                        free("1000.00", "5000.00"));

        assertThat(result.steps().get(platinumFund.id()).months()).isEqualTo(3);
        assertThat(result.steps().get(invest.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 3, null));
        // 500 in month 3, then 250 a month: 1,500 in month 7.
        assertThat(result.steps().get(car.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 7, d("500.00")));
        assertThat(result.ranks().get(Rank.PLATINUM))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(3)));
    }

    private static WaterfallInputs metLastMonth() {
        return new WaterfallInputs(
                free("1000.00", "5000.00").free(),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                true,
                d("0.07"),
                d("0.15"));
    }

    @Test
    void aDoneInvestingStepHoldsBackTheShareFromMonthOne() {
        // PlanSteps marks the investing step done when the share is already met.
        PlanStep invest =
                step(
                        "platinum:invest_share",
                        Rank.PLATINUM,
                        "invest_share",
                        "800.00",
                        "750.00",
                        null,
                        null);
        PlanStep car = goal(UUID.randomUUID().toString(), "500.00");

        var result =
                run(
                        layout(section(Rank.PLATINUM, invest), gap(Rank.PLATINUM, car)),
                        metThrough(Rank.GOLD),
                        metLastMonth());

        assertThat(result.steps().get(invest.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.REACHED, null, null));
        // 1,000 free less 15% of 5,000: 250 a month from month 1.
        assertThat(result.steps().get(car.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 2, d("250.00")));
    }

    @Test
    void withPlatinumReachedTheShareIsStillHeldBack() {
        PlanStep car = goal(UUID.randomUUID().toString(), "500.00");

        var result =
                run(layout(gap(Rank.PLATINUM, car)), metThrough(Rank.PLATINUM), metLastMonth());

        assertThat(result.steps().get(car.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 2, d("250.00")));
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
                        true,
                        d("0.07"),
                        d("0.15"));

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
                        false,
                        BigDecimal.ZERO,
                        d("0.15"));

        var result = run(layout(section(Rank.DIAMOND, diamond)), metThrough(Rank.PLATINUM), in);

        assertThat(result.steps().get(diamond.id()))
                .isEqualTo(new StepDate(ProjectionOutcome.PROJECTED, 5, d("1000.00")));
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
                        false,
                        BigDecimal.ZERO,
                        d("0.15"));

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
                .isEqualTo(new StepDate(ProjectionOutcome.REACHED, null, null));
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
}
