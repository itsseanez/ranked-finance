package com.rankedfinance.plan;

import static com.rankedfinance.plan.IncomeSourceBuilder.source;
import static com.rankedfinance.plan.PlanRoutes.cashFlow;
import static com.rankedfinance.plan.PlanRoutes.change;
import static com.rankedfinance.plan.PlanRoutes.d;
import static com.rankedfinance.plan.PlanRoutes.debt;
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

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.plan.LifeEvents.CostChange;
import com.rankedfinance.plan.PlanWaterfall.WaterfallInputs;
import com.rankedfinance.plan.UnreachableOptions.CategorySpend;
import com.rankedfinance.plan.UnreachableOptions.ExtraShifts;
import com.rankedfinance.plan.UnreachableOptions.LaterDate;
import com.rankedfinance.plan.UnreachableOptions.SmallerGoal;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankToday.Flows;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class UnreachableOptionsTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);
    static final LocalDate IN_SIX_MONTHS = LocalDate.of(2027, 6, 11);

    static final YearMonth OCT = YearMonth.of(2026, 10);
    static final YearMonth NOV = YearMonth.of(2026, 11);

    /** A shift pays 100.00, so one more a week adds 400.00 a month. */
    static final IncomeSource BAR =
            source().name("Bar").pays(IncomeType.TIPS, PaySchedule.WEEKLY, "500.00").build();

    private static MonthTotal spent(String key, String amount) {
        return new MonthTotal(key, CategoryKind.SPENDING, d(amount).negate());
    }

    private static Flows flows(List<MonthTotal> october, List<MonthTotal> november) {
        return new Flows(
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                List.of(NOV, OCT),
                Map.of(OCT, october, NOV, november));
    }

    private static UnreachableOptions.Inputs inputs(
            PlanLayout layout, WaterfallInputs in, List<IncomeSource> sources, Flows flows) {
        return new UnreachableOptions.Inputs(
                layout,
                PlanWaterfall.run(layout, metThrough(Rank.BRONZE), in, TODAY),
                in,
                sources,
                flows,
                TODAY);
    }

    /** The options of {@code goal}, the only goal of the route; null when it has none. */
    private static UnreachableOptions options(
            PlanStep goal, String free, List<IncomeSource> sources, PlanSection... ahead) {
        PlanSection[] route = java.util.Arrays.copyOf(ahead, ahead.length + 1);
        route[ahead.length] = gap(Rank.GOLD, goal);
        return UnreachableOptions.of(
                        inputs(layout(route), free(free), sources, Flows.none()), Map.of())
                .get(goal.id());
    }

    private static UnreachableOptions options(PlanStep goal, String free) {
        return options(goal, free, List.of());
    }

    // --- all four ---

    @Test
    void aLateGoalHasALaterDateASmallerAmountLessSpendingAndMoreShifts() {
        // 6,000 at 500 a month takes 12 months, and there are 6.
        UnreachableOptions options =
                options(goal("Trip", null, "6000.00", IN_SIX_MONTHS), "500.00", List.of(BAR));

        assertThat(options.laterDate())
                .isEqualTo(new LaterDate(LocalDate.of(2027, 12, 11), d("6000.00"), 6));
        assertThat(options.smallerGoal()).isEqualTo(new SmallerGoal(d("3000.00"), IN_SIX_MONTHS));
        assertThat(options.spendLess().monthlyReduction()).isEqualTo(d("500.00"));
        assertThat(options.spendLess().targetDate()).isEqualTo(IN_SIX_MONTHS);
        assertThat(options.spendLess().categories()).isEmpty();
        // One shift makes 900 a month, 7 months. Two make 1,300, 5 months.
        assertThat(options.extraShifts())
                .isEqualTo(
                        new ExtraShifts(
                                2,
                                "Bar",
                                IncomeType.TIPS,
                                d("100.00"),
                                true,
                                d("800.00"),
                                LocalDate.of(2027, 5, 11)));
    }

    // --- which goals ---

    @Test
    void onlyGoalsThatMissTheirDateHaveOptions() {
        PlanStep done = goal("Done", "900.00", "900.00", TODAY.minusDays(1));
        PlanStep onTime = goal("On time", null, "500.00", TODAY.plusMonths(1));
        PlanStep noDate = goal("No date", null, "500.00", null);
        PlanStep late = goal("Late", null, "500.00", TODAY.plusMonths(2));
        UnreachableOptions.Inputs in =
                inputs(
                        layout(gap(null, done, onTime, noDate, late)),
                        free("500.00"),
                        List.of(),
                        Flows.none());

        assertThat(UnreachableOptions.unreachable(in)).containsExactly(late);
        assertThat(UnreachableOptions.of(in, Map.of())).containsOnlyKeys(late.id());
    }

    @Test
    void aGoalWithNoDateAndNoPaceHasNothingToOffer() {
        PlanStep noDate = goal("No date", "50.00", "500.00", null);
        UnreachableOptions.Inputs in =
                inputs(layout(gap(null, noDate)), free("-1.00"), List.of(BAR), Flows.none());

        assertThat(UnreachableOptions.unreachable(in)).containsExactly(noDate);
        assertThat(UnreachableOptions.of(in, Map.of())).isEmpty();
    }

    @Test
    void nothingIsOfferedWhileWaitingOrWithoutHistory() {
        PlanStep late = goal("Late", null, "50000.00", IN_SIX_MONTHS);
        var waiting =
                inputs(
                        layout(cashFlow(), gap(null, late)),
                        free("500.00"),
                        List.of(BAR),
                        Flows.none());
        var unknown = inputs(layout(gap(null, late)), unknownFree(), List.of(BAR), Flows.none());

        for (UnreachableOptions.Inputs in : List.of(waiting, unknown)) {
            assertThat(UnreachableOptions.unreachable(in)).isEmpty();
            assertThat(UnreachableOptions.of(in, Map.of())).isEmpty();
        }
    }

    // --- a later date ---

    @Test
    void missingTheDateByADayIsAMonthLater() {
        LocalDate dayBefore = IN_SIX_MONTHS.minusDays(1);

        UnreachableOptions options = options(goal("Trip", null, "6000.00", dayBefore), "1000.00");

        assertThat(options.laterDate()).isEqualTo(new LaterDate(IN_SIX_MONTHS, d("6000.00"), 1));
        assertThat(options.smallerGoal()).isEqualTo(new SmallerGoal(d("5000.00"), dayBefore));
        assertThat(options.spendLess().monthlyReduction()).isEqualTo(d("200.00"));
    }

    @Test
    void aDatePassedOnlyHasALaterOne() {
        UnreachableOptions options =
                options(
                        goal("Trip", "400.00", "1000.00", LocalDate.of(2026, 9, 30)),
                        "100.00",
                        List.of(BAR));

        // 600 at 100 a month: June 2027, nine months after September.
        assertThat(options)
                .isEqualTo(
                        new UnreachableOptions(
                                new LaterDate(IN_SIX_MONTHS, d("1000.00"), 9), null, null, null));
    }

    @Test
    void aDateWithinTheMonthLeavesNoPaydayToChange() {
        UnreachableOptions options =
                options(
                        goal("Trip", "400.75", "1000.00", TODAY.plusDays(20)),
                        "900.00",
                        List.of(BAR));

        assertThat(options.laterDate().projectedOn()).isEqualTo(TODAY.plusMonths(1));
        assertThat(options.smallerGoal().reachableAmount()).isEqualTo(d("400.00"));
        assertThat(options.spendLess()).isNull();
        assertThat(options.extraShifts()).isNull();
    }

    @Test
    void monthsAvailableFollowsTheLengthOfEachMonth() {
        LocalDate endOfJanuary = LocalDate.of(2027, 1, 31);

        assertThat(months(endOfJanuary, LocalDate.of(2027, 2, 27))).isZero();
        assertThat(months(endOfJanuary, LocalDate.of(2027, 2, 28))).isEqualTo(1);
        assertThat(months(endOfJanuary, LocalDate.of(2027, 3, 30))).isEqualTo(1);
        assertThat(months(endOfJanuary, LocalDate.of(2027, 3, 31))).isEqualTo(2);
        assertThat(months(endOfJanuary, endOfJanuary)).isZero();
        assertThat(months(endOfJanuary, endOfJanuary.minusMonths(4))).isZero();
        assertThat(months(endOfJanuary, LocalDate.MAX)).isEqualTo(PlanWaterfall.MAX_MONTHS);
    }

    private static int months(LocalDate today, LocalDate targetDate) {
        return UnreachableOptions.monthsAvailable(today, targetDate);
    }

    // --- a smaller goal ---

    @Test
    void theStepsAheadTakeTheirMoneyFirst() {
        PlanSection card = section(Rank.SILVER, debt(Rank.SILVER, "card", "1000.00", "12"));
        PlanSection fund = section(Rank.GOLD, fund(Rank.GOLD, "0.00", "500.00"));
        PlanStep trip = goal("Trip", "200.00", "5000.00", TODAY.plusMonths(4));

        UnreachableOptions options = options(trip, "600.00", List.of(), card, fund);

        // 1,010.00 - 600; 414.10 and 185.90 to the fund; 314.10 and 285.90 here; then 600.00.
        assertThat(options.smallerGoal().reachableAmount()).isEqualTo(d("1085.00"));
        // The date holds for exactly that amount.
        PlanStep smaller = goal("Trip", "200.00", "1085.00", TODAY.plusMonths(4));
        assertThat(options(smaller, "600.00", List.of(), card, fund)).isNull();
    }

    // --- spending less ---

    @Test
    void theCutIsTheSmallestWholeDollarThatWorks() {
        // 899.50 in 4 months needs 224.875 a month: 124 leaves it 3.50 short, 125 is enough.
        PlanStep trip = goal("Trip", "100.50", "1000.00", TODAY.plusMonths(4));
        PlanLayout layout = layout(gap(null, trip));

        BigDecimal cut = options(trip, "100.00").spendLess().monthlyReduction();

        assertThat(cut).isEqualTo(d("125.00"));
        assertThat(PlanWaterfall.finishMonth(layout, free("224.00"), trip.id(), 4)).isEmpty();
        assertThat(PlanWaterfall.finishMonth(layout, free("225.00"), trip.id(), 4))
                .isEqualTo(OptionalInt.of(4));
    }

    @Test
    void theCutNeverPassesWhatIsSpent() {
        // 5,000.00 of income with 1,000.00 free is 4,000.00 of spending.
        PlanStep all = goal("Trip", null, "5000.00", TODAY.plusMonths(1));
        PlanStep more = goal("Trip", null, "5000.01", TODAY.plusMonths(1));

        assertThat(options(all, "1000.00").spendLess().monthlyReduction()).isEqualTo(d("4000.00"));
        assertThat(options(more, "1000.00").spendLess()).isNull();
        // Under a dollar of spending there is nothing to cut.
        assertThat(options(goal("Trip", null, "9000.00", TODAY.plusMonths(1)), "4999.50"))
                .extracting(UnreachableOptions::spendLess)
                .isNull();
    }

    private static List<CategorySpend> categories(Flows flows, Map<String, String> names) {
        PlanStep trip = goal("Trip", null, "6000.00", IN_SIX_MONTHS);
        return UnreachableOptions.of(
                        inputs(layout(gap(null, trip)), free("500.00"), List.of(), flows), names)
                .get(trip.id())
                .spendLess()
                .categories();
    }

    @Test
    void theCategoriesAreTheBiggestOnesPeopleCanChange() {
        Flows flows =
                flows(
                        List.of(
                                spent("housing.rent", "2000.00"),
                                spent("food.restaurants", "400.00"),
                                spent("food.groceries", "600.00"),
                                spent("shopping.clothing", "80.00"),
                                spent("food.coffee", "80.00")),
                        List.of(
                                spent("housing.rent", "2000.00"),
                                spent("food.restaurants", "200.00"),
                                spent("food.groceries", "600.00"),
                                spent("shopping.clothing", "80.00"),
                                spent("food.coffee", "80.00"),
                                // A refund, so it isn't spending.
                                spent("travel.flights", "-900.00")));

        assertThat(categories(flows, Map.of("food.groceries", "Groceries")))
                .containsExactly(
                        new CategorySpend("food.groceries", "Groceries", d("600.00")),
                        new CategorySpend("food.restaurants", "food.restaurants", d("300.00")),
                        new CategorySpend("food.coffee", "food.coffee", d("80.00")));
    }

    @Test
    void oneSmallChangeableCategoryStillComesAlone() {
        List<MonthTotal> month =
                List.of(spent("housing.rent", "2000.00"), spent("food.coffee", "5.00"));

        assertThat(categories(flows(month, month), Map.of()))
                .containsExactly(new CategorySpend("food.coffee", "food.coffee", d("5.00")));
    }

    @Test
    void billsAreNamedOnlyWhenThereIsNothingElse() {
        List<MonthTotal> month =
                List.of(spent("insurance.auto", "150.00"), spent("housing.rent", "2000.00"));

        assertThat(categories(flows(month, month), Map.of()))
                .extracting(CategorySpend::key)
                .containsExactly("housing.rent", "insurance.auto");
    }

    // --- extra shifts ---

    @ParameterizedTest
    @EnumSource(IncomeType.class)
    void extraShiftsAreOnlyForWorkThatHasThem(IncomeType type) {
        IncomeSource job = source().pays(type, PaySchedule.WEEKLY, "500.00").build();

        UnreachableOptions options =
                options(goal("Trip", null, "6000.00", IN_SIX_MONTHS), "500.00", List.of(job));

        switch (type) {
            case HOURLY, TIPS -> {
                assertThat(options.extraShifts().extraShiftsPerWeek()).isEqualTo(2);
                assertThat(options.extraShifts().sourceType()).isEqualTo(type);
            }
            case SALARY, COMMISSION, PER_DIEM, GIG, OTHER ->
                    assertThat(options.extraShifts()).isNull();
        }
    }

    @Test
    void theSameSourceAsWorkMoreIsUsed() {
        IncomeSource rideshare =
                source().name("Rideshare")
                        .pays(IncomeType.GIG, PaySchedule.BIWEEKLY, "900.00")
                        .extraShift("320.00")
                        .build();

        UnreachableOptions options =
                options(
                        goal("Trip", null, "6000.00", IN_SIX_MONTHS),
                        "500.00",
                        List.of(BAR, rideshare));

        assertThat(options.extraShifts().sourceName()).isEqualTo("Rideshare");
        assertThat(options.extraShifts().sourceType()).isEqualTo(IncomeType.GIG);
        assertThat(options.extraShifts().estimated()).isFalse();
        assertThat(options.extraShifts().addedMonthly()).isEqualTo(d("1280.00"));

        IncomeSource perDiem =
                source().name("Site")
                        .pays(IncomeType.PER_DIEM, PaySchedule.BIWEEKLY, "900.00")
                        .extraShift("320.00")
                        .build();
        assertThat(
                        options(
                                        goal("Trip", null, "6000.00", IN_SIX_MONTHS),
                                        "500.00",
                                        List.of(perDiem))
                                .extraShifts())
                .isNull();
    }

    @Test
    void fiveExtraShiftsAWeekIsTheMost() {
        // Five shifts add 2,000: 2,500 a month, 15,000 in 6 months.
        PlanStep five = goal("Trip", null, "15000.00", IN_SIX_MONTHS);
        PlanStep six = goal("Trip", null, "15000.01", IN_SIX_MONTHS);

        assertThat(options(five, "500.00", List.of(BAR)).extraShifts().extraShiftsPerWeek())
                .isEqualTo(5);
        assertThat(options(six, "500.00", List.of(BAR)).extraShifts()).isNull();
    }

    // --- nothing free ---

    @Test
    void lessSpendingOrMoreShiftsCanTurnNoPaceIntoADate() {
        PlanStep trip = goal("Trip", "300.00", "1500.00", IN_SIX_MONTHS);

        UnreachableOptions options = options(trip, "-200.00", List.of(BAR));

        assertThat(options.laterDate()).isNull();
        // Nothing more goes in at this pace, so it is what is there today.
        assertThat(options.smallerGoal().reachableAmount()).isEqualTo(d("300.00"));
        // 1,200 in 6 months is 200 a month, on top of the 200 short.
        assertThat(options.spendLess().monthlyReduction()).isEqualTo(d("400.00"));
        assertThat(options.extraShifts().extraShiftsPerWeek()).isEqualTo(1);
        assertThat(options.extraShifts().projectedOn()).isEqualTo(IN_SIX_MONTHS);
    }

    @Test
    void withNothingSavedThereIsNoSmallerGoal() {
        PlanStep trip = goal("Trip", null, "1200.00", IN_SIX_MONTHS);

        assertThat(options(trip, "0.00").smallerGoal()).isNull();
        assertThat(options(trip, "0.00").spendLess().monthlyReduction()).isEqualTo(d("200.00"));
    }

    // A cut can start the next debt's interest a month early, so a bigger cut isn't always
    // sooner. The one offered must still work.
    @Test
    void theCutOfferedAlwaysReachesTheDate() {
        PlanSection cards =
                section(
                        Rank.SILVER,
                        debt(Rank.SILVER, "a", "1000.00", "0"),
                        debt(Rank.SILVER, "b", "9000.00", "30"));
        for (int target = 200; target <= 4000; target += 100) {
            PlanStep trip = goal("Trip", null, target + ".00", TODAY.plusMonths(7));
            UnreachableOptions options = options(trip, "500.00", List.of(), cards);

            BigDecimal free = d("500.00").add(options.spendLess().monthlyReduction());

            assertThat(
                            PlanWaterfall.finishMonth(
                                    layout(cards, gap(Rank.GOLD, trip)),
                                    free(free.toPlainString()),
                                    trip.id(),
                                    7))
                    .isPresent();
        }
    }

    // --- life events ---

    @Test
    void anEventWithNothingToSaveIsNeverLate() {
        PlanStep daycare = pureCostChange("Daycare", TODAY.minusDays(3), "900.00", false);
        PlanStep late = goal("Late", null, "5000.00", IN_SIX_MONTHS);
        // Nothing is free, so every step that takes money is at no pace.
        UnreachableOptions.Inputs in =
                inputs(layout(gap(null, late, daycare)), free("0.00"), List.of(), Flows.none());

        assertThat(UnreachableOptions.unreachable(in)).containsExactly(late);
        assertThat(UnreachableOptions.of(in, Map.of())).containsOnlyKeys(late.id());
    }

    @Test
    void theOptionsCountTheEventsBeforeTheDate() {
        // 500 a month, then 100 from month 4: 1,500 and 300 by June 11, and 3,000 on time.
        PlanStep trip = goal("Trip", null, "3000.00", IN_SIX_MONTHS);

        UnreachableOptions options = optionsWith(trip, "500.00", change(4, "400.00"));

        assertThat(options.laterDate().monthsLater()).isEqualTo(12);
        assertThat(options.smallerGoal()).isEqualTo(new SmallerGoal(d("1800.00"), IN_SIX_MONTHS));
        assertThat(options.spendLess().monthlyReduction()).isEqualTo(d("200.00"));
        // One shift is 400 more a month, which makes 900 and then 500.
        assertThat(options.extraShifts().extraShiftsPerWeek()).isEqualTo(1);
        assertThat(options.extraShifts().projectedOn()).isEqualTo(TODAY.plusMonths(4));
    }

    @Test
    void theCutCanReachIntoWhatAnEventAdds() {
        // 4,000 is spent now and 1,500 more from the event: 5,500 to cut for 5,000 a month.
        PlanStep trip = goal("Trip", null, "10000.00", TODAY.plusMonths(2));

        assertThat(optionsWith(trip, "1000.00", change(1, "1500.00")).spendLess())
                .extracting(UnreachableOptions.SpendLess::monthlyReduction)
                .isEqualTo(d("5500.00"));
        // The most the changes come to at once counts, even when it goes away again.
        assertThat(
                        optionsWith(trip, "1000.00", change(1, "1500.00"), change(2, "-1500.00"))
                                .spendLess())
                .extracting(UnreachableOptions.SpendLess::monthlyReduction)
                .isEqualTo(d("5500.00"));
        // One after the date adds nothing to cut, and the month before one can't free more than
        // comes in.
        assertThat(optionsWith(trip, "1000.00", change(3, "1500.00")).spendLess())
                .extracting(UnreachableOptions.SpendLess::monthlyReduction)
                .isEqualTo(d("4000.00"));
        PlanStep more = goal("Trip", null, "10000.01", TODAY.plusMonths(2));
        assertThat(optionsWith(more, "1000.00", change(2, "1500.00")).spendLess()).isNull();
    }

    @Test
    void spendingCutDoesNotRaiseASpendingScaledRankAheadOfTheGoalWhenACostEnds() {
        // Income 5,000, expenses 4,000, free 1,000. Daycare ending (-1,000/mo from month 1) drops
        // Diamond from 48,000 to 36,000 (gap 1,000) and raises free to 2,000/mo. Diamond takes
        // all of month 1's surplus into investments, so month 2 alone must fund the 3,500 goal:
        // a $1,500/mo cut (2,000 + 1,500 = 3,500). Before separating spendingCut, probing the max
        // cut clamped addedSpending to 0 and jumped Diamond back to 48,000, returning null.
        PlanStep diamond = livable(Rank.DIAMOND, "35000.00", "48000.00");
        PlanStep trip = goal("Trip", null, "3500.00", TODAY.plusMonths(2));
        WaterfallInputs in =
                PlanRoutes.with(invested("1000.00", "35000.00", "0.00"), change(1, "-1000.00"));
        PlanLayout route = layout(section(Rank.DIAMOND, diamond), gap(Rank.DIAMOND, trip));

        UnreachableOptions options =
                UnreachableOptions.of(inputs(route, in, List.of(), Flows.none()), Map.of())
                        .get(trip.id());

        assertThat(options.spendLess()).isNotNull();
        assertThat(options.spendLess().monthlyReduction()).isEqualTo(d("1500.00"));
    }

    @Test
    void nearTotalSpendingCutStillWorksWithGoldAheadAndACostEnding() {
        // Income 5,000, expenses 4,000, free 1,000. Daycare ending (-1,000/mo from month 1) drops
        // Gold from 12,000 to 9,000 (gap 1,000) and raises free to 2,000/mo. Reaching 1,000 +
        // 8,800 = 9,800 in 2 months needs 4,900/mo, a $2,900/mo cut from the 4,000 baseline.
        PlanStep gold = fund(Rank.GOLD, "8000.00", "12000.00");
        PlanStep trip = goal("Trip", null, "8800.00", TODAY.plusMonths(2));
        WaterfallInputs in = PlanRoutes.with(free("1000.00"), change(1, "-1000.00"));
        PlanLayout route = layout(section(Rank.GOLD, gold), gap(Rank.GOLD, trip));

        UnreachableOptions options =
                UnreachableOptions.of(inputs(route, in, List.of(), Flows.none()), Map.of())
                        .get(trip.id());

        assertThat(options.spendLess()).isNotNull();
        assertThat(options.spendLess().monthlyReduction()).isEqualTo(d("2900.00"));
    }

    private static UnreachableOptions optionsWith(
            PlanStep goal, String free, CostChange... changes) {
        WaterfallInputs in = PlanRoutes.with(free(free), changes);
        return UnreachableOptions.of(
                        inputs(layout(gap(null, goal)), in, List.of(BAR), Flows.none()), Map.of())
                .get(goal.id());
    }
}
