package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.networth.NetWorthRepository.TypeDay;
import com.rankedfinance.reports.RecapMath.CategoryChange;
import com.rankedfinance.reports.RecapMath.CategoryLine;
import com.rankedfinance.reports.RecapMath.GroupLine;
import com.rankedfinance.reports.RecapMath.NetWorthRecap;
import com.rankedfinance.reports.RecapMath.Periods;
import com.rankedfinance.reports.RecapMath.RecapSummary;
import com.rankedfinance.reports.RecapMath.RecapYear;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class RecapMathTest {

    private static final YearMonth OCT = YearMonth.of(2026, 10);
    private static final YearMonth NOV = YearMonth.of(2026, 11);

    private static final Map<String, String> GROUPS =
            Map.of(
                    "food.groceries", "food",
                    "food.restaurants", "food",
                    "housing.rent", "housing");

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static MonthCategoryTotal spend(YearMonth m, String key, String positiveSpend) {
        return new MonthCategoryTotal(m, key, CategoryKind.SPENDING, d(positiveSpend).negate());
    }

    private static MonthCategoryTotal spend(String key, String positiveSpend) {
        return spend(NOV, key, positiveSpend);
    }

    private static MonthCategoryTotal income(YearMonth m, String amount) {
        return new MonthCategoryTotal(m, "income.paycheck", CategoryKind.INCOME, d(amount));
    }

    @Nested
    class Summary {

        private RecapSummary summary(
                List<MonthCategoryTotal> current,
                List<MonthCategoryTotal> previous,
                List<MonthCategoryTotal> window,
                int months) {
            CashFlow flow = ReportMath.cashFlow(current, Map.of(NOV, d("300")), GROUPS);
            return RecapMath.summary(flow, previous, window, months);
        }

        @Test
        void comparesWithTheLastPeriodAndTheAverage() {
            List<MonthCategoryTotal> now =
                    List.of(income(NOV, "5000.00"), spend("food.groceries", "4000.00"));
            List<MonthCategoryTotal> before =
                    List.of(income(OCT, "4000.00"), spend(OCT, "food.groceries", "3600.50"));
            List<MonthCategoryTotal> window = new java.util.ArrayList<>(now);
            window.addAll(before);

            RecapSummary s = summary(now, before, window, 2);

            assertThat(s.income()).isEqualByComparingTo("5000.00");
            assertThat(s.spending()).isEqualByComparingTo("4000.00");
            assertThat(s.saved()).isEqualByComparingTo("1000.00");
            assertThat(s.invested()).isEqualByComparingTo("300.00");
            assertThat(s.savingsRate()).isEqualTo(20);

            assertThat(s.previous().previousIncome()).isEqualByComparingTo("4000.00");
            assertThat(s.previous().previousSpending()).isEqualByComparingTo("3600.50");
            assertThat(s.previous().previousSaved()).isEqualByComparingTo("399.50");
            assertThat(s.previous().previousSavingsRate()).isEqualTo(10);
            assertThat(s.previous().incomeChange()).isEqualByComparingTo("1000.00");
            assertThat(s.previous().spendingChange()).isEqualByComparingTo("399.50");
            assertThat(s.previous().savedChange()).isEqualByComparingTo("600.50");
            assertThat(s.previous().savingsRateChange()).isEqualTo(10);

            assertThat(s.average().months()).isEqualTo(2);
            assertThat(s.average().income()).isEqualByComparingTo("4500.00");
            assertThat(s.average().spending()).isEqualByComparingTo("3800.25");
            assertThat(s.average().saved()).isEqualByComparingTo("699.75");
            // 1,399.50 saved of 9,000.00: the window's own rate, not the mean of 20 and 10.
            assertThat(s.average().savingsRate()).isEqualTo(16);
            assertThat(s.average().incomeChange()).isEqualByComparingTo("500.00");
            assertThat(s.average().spendingChange()).isEqualByComparingTo("199.75");
            assertThat(s.average().savedChange()).isEqualByComparingTo("300.25");
            assertThat(s.average().savingsRateChange()).isEqualTo(4);
        }

        @Test
        void theAveragesOnThePageAddUpAfterRounding() {
            // A third of 100.00 and of 50.00 each round, and 33.33 - 16.67 must be what's shown.
            RecapSummary s =
                    summary(
                            List.of(),
                            null,
                            List.of(income(NOV, "100.00"), spend("food.groceries", "50.00")),
                            3);

            assertThat(s.average().income()).isEqualByComparingTo("33.33");
            assertThat(s.average().spending()).isEqualByComparingTo("16.67");
            assertThat(s.average().saved()).isEqualByComparingTo("16.66");
        }

        @Test
        void noPriorPeriodAndTooFewMonthsHaveNoComparison() {
            RecapSummary s =
                    summary(
                            List.of(income(NOV, "100.00")),
                            null,
                            List.of(income(NOV, "100.00")),
                            1);

            assertThat(s.previous()).isNull();
            assertThat(s.average()).isNull();
            assertThat(s.savingsRate()).isEqualTo(100);
        }

        @Test
        void withNoIncomeThereIsNoRateAndNoRateChange() {
            RecapSummary s =
                    summary(
                            List.of(spend("food.groceries", "10.00")),
                            List.of(income(OCT, "100.00")),
                            List.of(spend("food.groceries", "10.00")),
                            2);

            assertThat(s.savingsRate()).isNull();
            assertThat(s.previous().previousSavingsRate()).isEqualTo(100);
            assertThat(s.previous().savingsRateChange()).isNull();
            assertThat(s.average().savingsRate()).isNull();
            assertThat(s.average().savingsRateChange()).isNull();
            assertThat(s.saved()).isEqualByComparingTo("-10.00");
        }

        @Test
        void aPriorPeriodWithNothingInItStillCompares() {
            RecapSummary s = summary(List.of(income(NOV, "100.00")), List.of(), List.of(), 0);

            assertThat(s.previous().previousIncome()).isEqualByComparingTo("0.00");
            assertThat(s.previous().incomeChange()).isEqualByComparingTo("100.00");
        }
    }

    @Nested
    class NetWorth {

        @Test
        void startEndAndChangePerGroupInPanelOrder() {
            LocalDate first = NOV.atDay(1);
            LocalDate last = NOV.atEndOfMonth();
            NetWorthRecap recap =
                    RecapMath.netWorth(
                            NetWorthByType.of(
                                    List.of(
                                            new TypeDay(first, "loans", d("-10000.00")),
                                            new TypeDay(first, "cash", d("1000.00")),
                                            new TypeDay(NOV.atDay(9), "cash", d("9999.00")),
                                            new TypeDay(last, "loans", d("-9000.00")),
                                            new TypeDay(last, "cash", d("1500.00")),
                                            new TypeDay(last, "investments", d("200.00")))));

            assertThat(recap.startDate()).isEqualTo(first);
            assertThat(recap.endDate()).isEqualTo(last);
            assertThat(recap.startTotal()).isEqualByComparingTo("-9000.00");
            assertThat(recap.endTotal()).isEqualByComparingTo("-7300.00");
            assertThat(recap.changeTotal()).isEqualByComparingTo("1700.00");
            assertThat(recap.groups())
                    .extracting(
                            g -> g.group(),
                            g -> g.start().toPlainString(),
                            g -> g.end().toPlainString(),
                            g -> g.change().toPlainString())
                    .containsExactly(
                            tuple("cash", "1000.00", "1500.00", "500.00"),
                            tuple("investments", "0", "200.00", "200.00"),
                            tuple("loans", "-10000.00", "-9000.00", "1000.00"));
        }

        @Test
        void noBalancesInThePeriodIsNothing() {
            assertThat(RecapMath.netWorth(NetWorthByType.of(List.of()))).isNull();
        }
    }

    @Nested
    class MonthlyCategories {

        @Test
        void theTopFiveLeavesWithSpendingBiggestFirst() {
            List<MonthCategoryTotal> now =
                    List.of(
                            spend("a.one", "10.00"),
                            spend("b.two", "50.00"),
                            spend("food.groceries", "50.00"),
                            spend("housing.rent", "900.00"),
                            spend("c.three", "5.00"),
                            spend("c.four", "1.00"),
                            spend("c.refunded", "-20.00"),
                            income(NOV, "5000.00"));
            List<MonthCategoryTotal> before = List.of(spend(OCT, "housing.rent", "850.00"));
            List<MonthCategoryTotal> window = List.of(spend(OCT, "housing.rent", "1750.00"));

            List<CategoryLine> top = RecapMath.topCategories(now, before, window, 2, GROUPS);

            assertThat(top)
                    .extracting(CategoryLine::key)
                    .containsExactly("housing.rent", "b.two", "food.groceries", "a.one", "c.three");
            CategoryLine rent = top.getFirst();
            assertThat(rent.groupKey()).isEqualTo("housing");
            assertThat(rent.previous()).isEqualByComparingTo("850.00");
            assertThat(rent.monthlyAverage()).isEqualByComparingTo("875.00");
            assertThat(rent.changeFromAverage()).isEqualByComparingTo("25.00");
            // Not in last month: zero, because there was a last month.
            assertThat(top.get(1).previous()).isEqualByComparingTo("0.00");

            CategoryLine alone = RecapMath.topCategories(now, null, window, 1, GROUPS).getFirst();
            assertThat(alone.previous()).isNull();
            assertThat(alone.monthlyAverage()).isNull();
            assertThat(alone.changeFromAverage()).isNull();
        }

        @Test
        void aUsualCategoryThatStoppedIsABigChange() {
            List<MonthCategoryTotal> now =
                    List.of(
                            spend("food.groceries", "500.00"),
                            spend("food.restaurants", "100.00"),
                            spend("new.thing", "40.00"),
                            spend("same.thing", "20.00"));
            List<MonthCategoryTotal> window =
                    List.of(
                            spend(OCT, "food.groceries", "800.00"),
                            spend(OCT, "food.restaurants", "400.00"),
                            spend(OCT, "travel.flights", "1200.00"),
                            spend(OCT, "same.thing", "40.00"),
                            income(OCT, "9000.00"));

            List<CategoryChange> changes = RecapMath.biggestChanges(now, window, 2, GROUPS);

            assertThat(changes)
                    .extracting(
                            CategoryChange::key,
                            c -> c.change().toPlainString(),
                            CategoryChange::percentChange)
                    .containsExactly(
                            tuple("travel.flights", "-600.00", -100),
                            // Same size: the increase comes first.
                            tuple("food.groceries", "100.00", 25),
                            tuple("food.restaurants", "-100.00", -50),
                            tuple("new.thing", "40.00", null));
            assertThat(changes.getFirst().amount()).isEqualByComparingTo("0.00");
            assertThat(changes.get(1).groupKey()).isEqualTo("food");
        }

        @Test
        void changesNeedTwoMonthsAndStopAtFive() {
            List<MonthCategoryTotal> now = new java.util.ArrayList<>();
            for (int i = 1; i <= 7; i++) {
                now.add(spend("k.c" + i, i + ".00"));
            }
            assertThat(RecapMath.biggestChanges(now, List.of(), 1, GROUPS)).isEmpty();
            assertThat(RecapMath.biggestChanges(now, List.of(), 2, GROUPS))
                    .extracting(CategoryChange::key)
                    .containsExactly("k.c7", "k.c6", "k.c5", "k.c4", "k.c3");
        }

        @Test
        void aHugePercentIsCappedNotAnError() {
            List<CategoryChange> changes =
                    RecapMath.biggestChanges(
                            List.of(spend("housing.rent", "9000000.00")),
                            List.of(spend("housing.rent", "0.02")),
                            2,
                            GROUPS);

            assertThat(changes.getFirst().percentChange()).isEqualTo(Integer.MAX_VALUE);
        }
    }

    @Nested
    class YearlyGroups {

        @Test
        void unionsThisYearAndLast() {
            List<MonthCategoryTotal> now =
                    List.of(
                            spend("food.groceries", "250.00"),
                            spend(OCT, "food.restaurants", "50.00"),
                            spend("housing.rent", "700.00"),
                            spend("shopping.clothing", "-30.00"));
            List<MonthCategoryTotal> before =
                    List.of(
                            spend(OCT, "food.groceries", "400.00"),
                            spend(OCT, "travel.flights", "90.00"),
                            spend(OCT, "gifts.refunded", "-10.00"));

            List<GroupLine> groups = RecapMath.groups(now, before, GROUPS);

            assertThat(groups)
                    .extracting(
                            GroupLine::key,
                            g -> g.amount().toPlainString(),
                            g -> g.previous().toPlainString(),
                            g -> g.change().toPlainString(),
                            GroupLine::percentChange,
                            GroupLine::share)
                    .containsExactly(
                            tuple("housing", "700.00", "0.00", "700.00", null, 70),
                            tuple("food", "300.00", "400.00", "-100.00", -25, 30),
                            // Last year only: still listed. A group only refunded last year isn't.
                            tuple("travel", "0.00", "90.00", "-90.00", -100, null),
                            tuple("shopping", "-30.00", "0.00", "-30.00", null, null));
        }

        @Test
        void withNoPriorYearThereIsNothingToCompare() {
            GroupLine food =
                    RecapMath.groups(List.of(spend("food.groceries", "10.00")), null, GROUPS)
                            .getFirst();

            assertThat(food.previous()).isNull();
            assertThat(food.change()).isNull();
            assertThat(food.percentChange()).isNull();
            assertThat(food.share()).isEqualTo(100);
        }

        @Test
        void sharesAreUnknownWhenRefundsBeatSpending() {
            assertThat(
                            RecapMath.groups(
                                    List.of(
                                            spend("food.groceries", "10.00"),
                                            spend("shopping.clothing", "-10.00")),
                                    null,
                                    GROUPS))
                    .extracting(GroupLine::share)
                    .containsOnlyNulls();
        }
    }

    @Nested
    class BestAndWorst {

        private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);

        private IncomeSpending.Month month(int month, String saved, Integer rate) {
            return new IncomeSpending.Month(
                    YearMonth.of(2026, month), d("0"), d("0"), d(saved), rate);
        }

        @Test
        void picksByRateThenSavedAmongCompleteMonthsWithIncome() {
            var picked =
                    RecapMath.bestAndWorst(
                            List.of(
                                    month(1, "500.00", 20),
                                    month(2, "600.00", 20),
                                    month(3, "-50.00", -5),
                                    month(4, "-90.00", -5),
                                    month(5, "-9000.00", null), // no income
                                    month(12, "9000.00", 90)), // still going
                            TODAY);

            assertThat(picked.best().month()).isEqualTo(YearMonth.of(2026, 2));
            assertThat(picked.worst().month()).isEqualTo(YearMonth.of(2026, 4));
        }

        @Test
        void oneMonthIsOnlyTheBestAndNoneIsNeither() {
            var one = RecapMath.bestAndWorst(List.of(month(1, "5.00", 1)), TODAY);
            assertThat(one.best().month()).isEqualTo(YearMonth.of(2026, 1));
            assertThat(one.worst()).isNull();

            var none = RecapMath.bestAndWorst(List.of(month(12, "5.00", 1)), TODAY);
            assertThat(none.best()).isNull();
            assertThat(none.worst()).isNull();
        }

        @Test
        void identicalMonthsStillGiveTwoDifferentMonths() {
            var picked =
                    RecapMath.bestAndWorst(
                            List.of(month(1, "5.00", 1), month(2, "5.00", 1)), TODAY);

            assertThat(picked.best().month()).isNotEqualTo(picked.worst().month());
        }

        @Test
        void aMonthEndingTodayIsNotCompleteYet() {
            var picked =
                    RecapMath.bestAndWorst(
                            List.of(month(11, "5.00", 1)), LocalDate.of(2026, 11, 30));

            assertThat(picked.best()).isNull();
        }
    }

    @Nested
    class PeriodList {

        private Periods periods(String earliest, String today) {
            return RecapMath.periods(
                    Optional.ofNullable(earliest).map(LocalDate::parse), LocalDate.parse(today));
        }

        @Test
        void completeMonthsAndYearsNewestFirst() {
            Periods p = periods("2025-11-20", "2026-02-03");

            assertThat(p.months())
                    .containsExactly(
                            YearMonth.of(2026, 1), YearMonth.of(2025, 12), YearMonth.of(2025, 11));
            assertThat(p.years())
                    .containsExactly(new RecapYear(2026, true), new RecapYear(2025, false));
        }

        @Test
        void januaryHasNoYearToDate() {
            Periods p = periods("2025-12-31", "2026-01-31");

            assertThat(p.months()).containsExactly(YearMonth.of(2025, 12));
            assertThat(p.years()).containsExactly(new RecapYear(2025, false));
        }

        @Test
        void trackingThatBeganThisMonthHasNoMonthYet() {
            Periods p = periods("2026-03-01", "2026-03-31");

            assertThat(p.months()).isEmpty();
            assertThat(p.years()).containsExactly(new RecapYear(2026, true));
        }

        @Test
        void nothingTrackedOrOnlyFutureRowsIsEmpty() {
            for (String earliest : new String[] {null, "2027-01-05"}) {
                Periods p = periods(earliest, "2026-03-31");
                assertThat(p.months()).isEmpty();
                assertThat(p.years()).isEmpty();
            }
        }
    }
}
