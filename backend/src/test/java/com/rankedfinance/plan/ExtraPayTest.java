package com.rankedfinance.plan;

import static com.rankedfinance.plan.PlanRoutes.change;
import static com.rankedfinance.plan.PlanRoutes.cover;
import static com.rankedfinance.plan.PlanRoutes.d;
import static com.rankedfinance.plan.PlanRoutes.debt;
import static com.rankedfinance.plan.PlanRoutes.done;
import static com.rankedfinance.plan.PlanRoutes.enterApr;
import static com.rankedfinance.plan.PlanRoutes.free;
import static com.rankedfinance.plan.PlanRoutes.fund;
import static com.rankedfinance.plan.PlanRoutes.gap;
import static com.rankedfinance.plan.PlanRoutes.goal;
import static com.rankedfinance.plan.PlanRoutes.invested;
import static com.rankedfinance.plan.PlanRoutes.layout;
import static com.rankedfinance.plan.PlanRoutes.livable;
import static com.rankedfinance.plan.PlanRoutes.metThrough;
import static com.rankedfinance.plan.PlanRoutes.pureCostChange;
import static com.rankedfinance.plan.PlanRoutes.section;
import static com.rankedfinance.plan.PlanRoutes.unknownFree;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.plan.PlanWaterfall.WaterfallInputs;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ExtraPayTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    /** Extra pay of {@code extra} this month, over 5,000.00 of steady pay. */
    private static ExtraPay extra(
            String extra, PlanLayout layout, Rank metThrough, WaterfallInputs in) {
        return ExtraPay.of(
                        d("5000.00"),
                        d("5000.00").add(d(extra)),
                        BigDecimal.ZERO,
                        layout,
                        metThrough(metThrough),
                        in,
                        TODAY)
                .orElseThrow();
    }

    private static Optional<ExtraPay> earned(String steady, String thisMonth, String lastMonth) {
        return ExtraPay.of(
                d(steady),
                d(thisMonth),
                d(lastMonth),
                layout(section(Rank.GOLD, fund(Rank.GOLD, "0.00", "10000.00"))),
                metThrough(Rank.SILVER),
                free("1000.00"),
                TODAY);
    }

    // --- which month ---

    @Test
    void thisMonthCountsOnceItPassesSteadyPay() {
        ExtraPay extra = earned("4000.00", "4500.00", "9000.00").orElseThrow();

        assertThat(extra.period()).isEqualTo(ExtraPay.Period.CURRENT_MONTH);
        assertThat(extra.period().key()).isEqualTo("current_month");
        assertThat(extra.steadyMonthly()).isEqualTo("4000.00");
        assertThat(extra.earnedIncome()).isEqualTo("4500.00");
        assertThat(extra.extraAmount()).isEqualTo("500.00");
    }

    @Test
    void untilThenLastMonthDoes() {
        ExtraPay extra = earned("4000.00", "4000.00", "4300.00").orElseThrow();

        assertThat(extra.period().key()).isEqualTo("last_month");
        assertThat(extra.earnedIncome()).isEqualTo("4300.00");
        assertThat(extra.extraAmount()).isEqualTo("300.00");
    }

    @Test
    void noExtraWithoutPayAboveASteadyAmount() {
        assertThat(earned("4000.00", "1000.00", "4000.00")).isEmpty();
        // No steady pay: everything would look extra.
        assertThat(earned("0.00", "1000.00", "4000.00")).isEmpty();
    }

    // --- days closer ---

    @Test
    void daysAreThePartOfAMonthTheMoneySaves() {
        PlanLayout layout = layout(section(Rank.GOLD, fund(Rank.GOLD, "8000.00", "10000.00")));

        ExtraPay extra = extra("500.00", layout, Rank.SILVER, free("1000.00"));

        // 2,000 at 1,000 a month: Feb 11. With 500 now it's half a month sooner, and the month
        // from Jan 11 to Feb 11 has 31 days.
        assertThat(extra.stepId()).isEqualTo("gold:save_emergency_fund");
        assertThat(extra.stepDaysCloser()).isEqualTo(16);
        assertThat(extra.rank()).isEqualTo(Rank.GOLD);
        assertThat(extra.rankDaysCloser()).isEqualTo(16);
    }

    @Test
    void aSmallExtraIsNotRoundedUpToADay() {
        PlanLayout layout = layout(section(Rank.GOLD, fund(Rank.GOLD, "8000.00", "10000.00")));

        assertThat(extra("1.00", layout, Rank.SILVER, free("1000.00")).stepDaysCloser()).isZero();
    }

    @Test
    void enoughToFinishTheStepNowSavesAllItsDaysAndTheRestRollsOn() {
        PlanStep bronze = fund(Rank.BRONZE, "500.00", "1000.00");
        PlanStep trip = goal("trip", "1500.00");
        PlanStep card = debt(Rank.SILVER, "card", "1000.00", "0");
        PlanLayout layout =
                layout(
                        section(Rank.BRONZE, bronze),
                        gap(Rank.BRONZE, trip),
                        section(Rank.SILVER, card));

        ExtraPay extra = extra("1000.00", layout, Rank.IRON, free("1000.00"));

        // The fund was half a month away (Dec 11 to Jan 11 has 31 days: 15.5).
        assertThat(extra.stepId()).isEqualTo(bronze.id());
        assertThat(extra.stepDaysCloser()).isEqualTo(16);
        assertThat(extra.rank()).isEqualTo(Rank.BRONZE);
        assertThat(extra.rankDaysCloser()).isEqualTo(16);
        // The other 500 is already in the goal, so everything after it moves up a full month:
        // 3,000 in all is 3 months, and 2,000 is 2.
        var baseline = PlanWaterfall.finishTimes(layout, free("1000.00"), BigDecimal.ZERO);
        var boosted = PlanWaterfall.finishTimes(layout, free("1000.00"), d("1000.00"));
        assertThat(baseline.get(card.id())).isEqualByComparingTo("3");
        assertThat(boosted.get(card.id())).isEqualByComparingTo("2");
        assertThat(boosted.get(trip.id())).isEqualByComparingTo("1");
        assertThat(boosted.get(bronze.id())).isEqualByComparingTo("0");
    }

    @Test
    void aGoalFirstStillReportsTheNextRank() {
        PlanStep trip = goal("trip", "1000.00");
        PlanLayout layout =
                layout(
                        gap(Rank.SILVER, trip),
                        section(Rank.GOLD, fund(Rank.GOLD, "0.00", "1000.00")));

        ExtraPay extra = extra("1000.00", layout, Rank.SILVER, free("1000.00"));

        assertThat(extra.stepId()).isEqualTo("trip");
        assertThat(extra.stepDaysCloser()).isEqualTo(31);
        assertThat(extra.rank()).isEqualTo(Rank.GOLD);
        assertThat(extra.rankDaysCloser()).isEqualTo(31);
    }

    @Test
    void aRankWaitsForAllItsStepsWhichShareOneFund() {
        // Platinum's covers are cumulative: 6,000, then 9,000, in the one fund holding 5,000.
        PlanLayout layout =
                layout(
                        section(
                                Rank.PLATINUM,
                                cover(Rank.PLATINUM, "car", "5000.00", "6000.00"),
                                cover(Rank.PLATINUM, "boat", "5000.00", "9000.00")));

        ExtraPay extra = extra("2000.00", layout, Rank.GOLD, free("1000.00"));

        // The first cover was a month away. The rank was 4 months away and is now 2: Apr 11 to
        // Feb 11.
        assertThat(extra.stepDaysCloser()).isEqualTo(31);
        assertThat(extra.rankDaysCloser()).isEqualTo(59);
    }

    @Test
    void aDebtsInterestIsSavedToo() {
        PlanLayout costly = layout(section(Rank.SILVER, debt(Rank.SILVER, "c", "10000.00", "24")));
        PlanLayout free = layout(section(Rank.SILVER, debt(Rank.SILVER, "c", "10000.00", "0")));

        int withInterest = extra("1000.00", costly, Rank.BRONZE, free("500.00")).stepDaysCloser();
        int without = extra("1000.00", free, Rank.BRONZE, free("500.00")).stepDaysCloser();

        // 1,000 is 2 months of payments: Aug 11 back to Jun 11, 2028 is 61 days.
        assertThat(without).isEqualTo(61);
        assertThat(withInterest).isGreaterThan(without);
    }

    // The plan's dates charge a debt a full month's interest in the month its turn comes. Counting
    // that here would let a small extra start the second debt earlier and "cost" more than it
    // brought.
    @Test
    void aSmallExtraNeverPushesTheNextDebtBack() {
        PlanLayout layout =
                layout(
                        section(
                                Rank.SILVER,
                                debt(Rank.SILVER, "small", "1000.00", "0"),
                                debt(Rank.SILVER, "big", "10000.00", "24")));

        BigDecimal baseline =
                PlanWaterfall.finishTimes(layout, free("1000.00"), BigDecimal.ZERO)
                        .get("silver:pay_off_debt:big");
        BigDecimal boosted =
                PlanWaterfall.finishTimes(layout, free("1000.00"), d("50.00"))
                        .get("silver:pay_off_debt:big");

        assertThat(boosted).isLessThan(baseline);
        assertThat(extra("50.00", layout, Rank.BRONZE, free("1000.00")).rankDaysCloser())
                .isPositive();
    }

    @Test
    void moneyLeftAfterEveryDebtIsInvested() {
        PlanLayout layout =
                layout(section(Rank.DIAMOND, livable(Rank.DIAMOND, "99000.00", "110000.00")));

        // Without growth: 11,000 more is 11 months, 9,000 is 9 (Sep 11 to Nov 11, 2027).
        assertThat(
                        extra("2000.00", layout, Rank.PLATINUM, invested("1000.00", "99000", "0"))
                                .stepDaysCloser())
                .isEqualTo(61);
        // Growth alone gets there with nothing free, and the extra still helps.
        assertThat(
                        extra("2000.00", layout, Rank.PLATINUM, invested("0.00", "99000", "0.07"))
                                .stepDaysCloser())
                .isPositive();
    }

    @Test
    void doneStepsAreSkipped() {
        PlanStep card = debt(Rank.SILVER, "card", "1000.00", "0");
        PlanLayout layout = layout(section(Rank.SILVER, done(Rank.SILVER, "old"), card));

        ExtraPay extra = extra("1000.00", layout, Rank.BRONZE, free("1000.00"));

        assertThat(extra.stepId()).isEqualTo(card.id());
        assertThat(extra.stepDaysCloser()).isEqualTo(31);
        assertThat(extra.rankDaysCloser()).isEqualTo(31);
    }

    // --- nothing to count days against ---

    @Test
    void withNothingFreeThereIsNoDateToMoveCloser() {
        PlanLayout layout = layout(section(Rank.GOLD, fund(Rank.GOLD, "9000.00", "10000.00")));

        for (String none : new String[] {"0.00", "-200.00"}) {
            ExtraPay extra = extra("2000.00", layout, Rank.SILVER, free(none));
            assertThat(extra.extraAmount()).isEqualTo("2000.00");
            assertThat(extra.stepId()).isEqualTo("gold:save_emergency_fund");
            assertThat(extra.stepDaysCloser()).isNull();
            assertThat(extra.rankDaysCloser()).isNull();
        }
        assertThat(extra("2000.00", layout, Rank.SILVER, unknownFree()).stepDaysCloser()).isNull();
    }

    @Test
    void anActionStepHasNoDate() {
        PlanStep noApr = enterApr(Rank.SILVER, "loan");
        PlanLayout layout =
                layout(section(Rank.SILVER, noApr, debt(Rank.SILVER, "card", "1000.00", "0")));

        ExtraPay extra = extra("500.00", layout, Rank.BRONZE, free("1000.00"));

        assertThat(extra.stepId()).isEqualTo(noApr.id());
        assertThat(extra.stepDaysCloser()).isNull();
        assertThat(extra.rank()).isEqualTo(Rank.SILVER);
        assertThat(extra.rankDaysCloser()).isNull();
    }

    @Test
    void aFinishedPlanStillReportsTheExtra() {
        ExtraPay extra = extra("500.00", layout(), Rank.LEGEND, free("1000.00"));

        assertThat(extra.extraAmount()).isEqualTo("500.00");
        assertThat(extra.stepId()).isNull();
        assertThat(extra.stepDaysCloser()).isNull();
        assertThat(extra.rank()).isNull();
        assertThat(extra.rankDaysCloser()).isNull();
    }

    @Test
    void spendingMoreThanComesInHasNoDatesToMoveCloser() {
        ExtraPay extra =
                extra(
                        "900.00",
                        layout(
                                PlanRoutes.cashFlow(),
                                gap(Rank.SILVER, goal("trip", "100.00")),
                                section(Rank.GOLD, fund(Rank.GOLD, "0.00", "500.00"))),
                        Rank.SILVER,
                        free("1000.00"));

        assertThat(extra.extraAmount()).isEqualTo("900.00");
        assertThat(extra.stepId()).isEqualTo("cash_flow:spend_less_than_income");
        assertThat(extra.stepDaysCloser()).isNull();
        assertThat(extra.rank()).isEqualTo(Rank.GOLD);
        assertThat(extra.rankDaysCloser()).isNull();
    }

    // --- life events ---

    @Test
    void anEventWithNothingToSaveIsNotWhatExtraPayBringsCloser() {
        PlanStep daycare = pureCostChange("Daycare", TODAY.plusMonths(1), "500.00", false);
        PlanStep gold = fund(Rank.GOLD, "8000.00", "8500.00");
        PlanLayout layout = layout(gap(null, daycare), section(Rank.GOLD, gold));
        // From January 11 on 500 a month is free, and Gold asks for 1,500 more: 500 to 8,500
        // finishes in month 1, before that.
        WaterfallInputs in = PlanRoutes.with(free("1000.00"), change(2, "500.00"));

        ExtraPay extra = extra("500.00", layout, Rank.SILVER, in);

        assertThat(extra.stepId()).isEqualTo(gold.id());
        // Half of a 31-day month, all of it saved.
        assertThat(extra.stepDaysCloser()).isEqualTo(16);
        assertThat(extra.rankDaysCloser()).isEqualTo(16);
    }

    @Test
    void daysCloserCountTheEvent() {
        PlanStep gold = fund(Rank.GOLD, "0.00", "3000.00");
        PlanLayout layout = layout(section(Rank.GOLD, gold));
        // 1,000 in month 1, then 4,500 is asked for at 500 a month: month 8, July 11 to August 11.
        // With 500 now it is month 7, so 31 days.
        WaterfallInputs in = PlanRoutes.with(free("1000.00"), change(2, "500.00"));

        assertThat(extra("500.00", layout, Rank.SILVER, in).stepDaysCloser()).isEqualTo(31);
    }
}
