package com.rankedfinance.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FreeMoneyTest {

    static final YearMonth OCT = YearMonth.of(2026, 10);
    static final YearMonth NOV = YearMonth.of(2026, 11);
    static final List<YearMonth> BOTH = List.of(NOV, OCT);

    private static BigDecimal d(String s) {
        return new BigDecimal(s);
    }

    private static List<MonthTotal> spent(String amount) {
        return List.of(new MonthTotal("food.groceries", CategoryKind.SPENDING, d(amount)));
    }

    @Test
    void freeIsIncomeMinusExpenses() {
        var result =
                FreeMoney.of(
                        BOTH,
                        Map.of(OCT, d("5000.00"), NOV, d("5200.00")),
                        Map.of(OCT, spent("-3000.00"), NOV, spent("-3400.00")),
                        2);

        assertThat(result).isPresent();
        assertThat(result.get().income()).isEqualByComparingTo("5100.00");
        assertThat(result.get().expenses()).isEqualByComparingTo("3200.00");
        assertThat(result.get().free()).isEqualByComparingTo("1900.00");
        assertThat(result.get().months()).isEqualTo(2);
    }

    @Test
    void oneMonthIsNotEnough() {
        var result =
                FreeMoney.of(
                        List.of(NOV), Map.of(NOV, d("5000.00")), Map.of(NOV, spent("-3000.00")), 2);

        assertThat(result).isEmpty();
    }

    @Test
    void aMonthWithNoIncomeCountsAsZero() {
        var result =
                FreeMoney.of(
                        BOTH,
                        Map.of(NOV, d("4000.00")),
                        Map.of(OCT, spent("-1000.00"), NOV, spent("-1000.00")),
                        2);

        assertThat(result.orElseThrow().income()).isEqualByComparingTo("2000.00");
        assertThat(result.orElseThrow().free()).isEqualByComparingTo("1000.00");
    }

    @Test
    void freeCanBeNegative() {
        var result =
                FreeMoney.of(
                        BOTH,
                        Map.of(OCT, d("2000.00"), NOV, d("2000.00")),
                        Map.of(OCT, spent("-2500.00"), NOV, spent("-2700.00")),
                        2);

        assertThat(result.orElseThrow().free()).isEqualByComparingTo("-600.00");
    }

    @Test
    void refundsLowerExpenses() {
        var oct =
                List.of(
                        new MonthTotal("food.groceries", CategoryKind.SPENDING, d("-1000.00")),
                        new MonthTotal("shopping.general", CategoryKind.SPENDING, d("200.00")));
        var result =
                FreeMoney.of(
                        BOTH,
                        Map.of(OCT, d("3000.00"), NOV, d("3000.00")),
                        Map.of(OCT, oct, NOV, spent("-800.00")),
                        2);

        assertThat(result.orElseThrow().expenses()).isEqualByComparingTo("800.00");
    }

    @Test
    void incomeLeavesOutInterestDividendsAndTaxRefunds() {
        var month =
                List.of(
                        new MonthTotal("income.paycheck", CategoryKind.INCOME, d("4000.00")),
                        new MonthTotal("income.other", CategoryKind.INCOME, d("100.00")),
                        new MonthTotal("income.interest", CategoryKind.INCOME, d("9.00")),
                        new MonthTotal("income.dividends", CategoryKind.INCOME, d("8.00")),
                        new MonthTotal("income.tax_refund", CategoryKind.INCOME, d("700.00")),
                        new MonthTotal("food.groceries", CategoryKind.SPENDING, d("-50.00")));

        assertThat(FreeMoney.incomeByMonth(Map.of(NOV, month)))
                .containsOnlyKeys(NOV)
                .extractingByKey(NOV)
                .satisfies(v -> assertThat(v).isEqualByComparingTo("4100.00"));
    }

    @Test
    void steadyIncomeReplacesTheAverageButNotTheExpenses() {
        var result =
                FreeMoney.withSteadyIncome(
                        d("4500"), BOTH, Map.of(OCT, spent("-3000.00"), NOV, spent("-3400.00")), 2);

        assertThat(result)
                .contains(new FreeMoney(d("4500.00"), d("3200.00"), d("1300.00"), 2, true));
    }

    @Test
    void steadyIncomeStillNeedsTheMonthsForExpenses() {
        assertThat(
                        FreeMoney.withSteadyIncome(
                                d("4500.00"), List.of(NOV), Map.of(NOV, spent("-3000.00")), 2))
                .isEmpty();
    }

    @Test
    void averagedIncomeIsNotSteady() {
        var result = FreeMoney.of(BOTH, Map.of(NOV, d("4000.00")), Map.of(), 2).orElseThrow();

        assertThat(result.steady()).isFalse();
        assertThat(new FreeMoney(d("1"), d("1"), d("0"), 2).steady()).isFalse();
    }

    @Test
    void earningMoreRaisesIncomeAndWhatIsFree() {
        var more =
                new FreeMoney(d("4000.00"), d("4500.00"), d("-500.00"), 3, true)
                        .earningMore(d("800.00"));

        assertThat(more).isEqualTo(new FreeMoney(d("4800.00"), d("4500.00"), d("300.00"), 3, true));
    }

    @Test
    void spendingLessLowersExpensesAndRaisesWhatIsFree() {
        var less =
                new FreeMoney(d("4000.00"), d("4500.00"), d("-500.00"), 3, true)
                        .spendingLess(d("800.00"));

        assertThat(less).isEqualTo(new FreeMoney(d("4000.00"), d("3700.00"), d("300.00"), 3, true));
    }
}
