package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SpendingMonthsTest {

    static final YearMonth CURRENT = YearMonth.of(2026, 12);

    /** The fewest months that make a median, from the shipped data (2). */
    static final int MIN = TestRankRules.shipped().minMonths();

    private static BigDecimal d(String s) {
        return new BigDecimal(s);
    }

    private static MonthTotal spend(String key, String amount) {
        return new MonthTotal(key, CategoryKind.SPENDING, d(amount));
    }

    @Test
    void currentMonthIsNeverUsed() {
        List<YearMonth> months = SpendingMonths.eligible(CURRENT, LocalDate.of(2026, 12, 1), 6);
        assertThat(months).isEmpty();
        assertThat(SpendingMonths.eligible(CURRENT, LocalDate.of(2026, 11, 1), 6))
                .containsExactly(YearMonth.of(2026, 11));
    }

    @Test
    void aPartialFirstMonthIsLeftOut() {
        assertThat(SpendingMonths.eligible(CURRENT, LocalDate.of(2026, 8, 14), 6))
                .containsExactly(
                        YearMonth.of(2026, 11), YearMonth.of(2026, 10), YearMonth.of(2026, 9));
        assertThat(SpendingMonths.eligible(CURRENT, LocalDate.of(2026, 8, 1), 6))
                .hasSize(4)
                .last()
                .isEqualTo(YearMonth.of(2026, 8));
    }

    @Test
    void atMostSixNewestFirst() {
        assertThat(SpendingMonths.eligible(CURRENT, LocalDate.of(2020, 1, 1), 6))
                .containsExactly(
                        YearMonth.of(2026, 11),
                        YearMonth.of(2026, 10),
                        YearMonth.of(2026, 9),
                        YearMonth.of(2026, 8),
                        YearMonth.of(2026, 7),
                        YearMonth.of(2026, 6));
    }

    @Test
    void noTransactionsMeansNoMonths() {
        assertThat(SpendingMonths.eligible(CURRENT, null, 6)).isEmpty();
    }

    @Test
    void medianOfSixIsTheMeanOfTheMiddleTwo() {
        Optional<BigDecimal> median =
                SpendingMonths.median(
                        List.of(d("1000"), d("1200"), d("1400"), d("1600"), d("9000"), d("1100")),
                        MIN);
        assertThat(median).contains(d("1300.00"));
        assertThat(median.get().scale()).isEqualTo(2);
    }

    @Test
    void medianOfAnOddCountIsTheMiddleValue() {
        assertThat(SpendingMonths.median(List.of(d("300"), d("100"), d("200")), MIN))
                .contains(d("200.00"));
    }

    @Test
    void medianRoundsHalfUpToCents() {
        assertThat(SpendingMonths.median(List.of(d("0.01"), d("0.02")), MIN)).contains(d("0.02"));
    }

    @Test
    void oneMonthIsNotEnough() {
        assertThat(SpendingMonths.median(List.of(d("1000")), MIN)).isEmpty();
        assertThat(SpendingMonths.median(List.of(), MIN)).isEmpty();
    }

    @Test
    void theFewestMonthsIsData() {
        List<BigDecimal> two = List.of(d("1000"), d("2000"));
        assertThat(SpendingMonths.median(two, 2)).contains(d("1500.00"));
        assertThat(SpendingMonths.median(two, 3)).isEmpty();
        assertThat(SpendingMonths.median(List.of(d("1000")), 1)).contains(d("1000.00"));
        // No months is never a median, whatever the data says.
        assertThat(SpendingMonths.median(List.of(), 0)).isEmpty();
    }

    @Test
    void debtPaymentsAreLeftOutButTheMortgageStays() {
        List<MonthTotal> month =
                List.of(
                        spend("housing.mortgage", "-1500.00"),
                        spend("food.groceries", "-400.00"),
                        spend("transport.car_payment", "-300.00"),
                        spend("debt.student_loan", "-200.00"),
                        spend("debt.personal_loan", "-100.00"),
                        spend("debt.interest_fees", "-50.00"),
                        new MonthTotal("income.paycheck", CategoryKind.INCOME, d("5000.00")),
                        new MonthTotal("transfer.investment", CategoryKind.TRANSFER, d("-700.00")));
        assertThat(SpendingMonths.spending(month, Set.of())).isEqualByComparingTo("2550.00");
        assertThat(SpendingMonths.spending(month, SpendingMonths.DEBT_PAYMENT_KEYS))
                .isEqualByComparingTo("1900.00");
    }

    @Test
    void refundsLowerSpendingButNeverBelowZero() {
        assertThat(
                        SpendingMonths.spending(
                                List.of(
                                        spend("shopping.clothing", "-80.00"),
                                        spend("shopping.home", "30.00")),
                                Set.of()))
                .isEqualByComparingTo("50.00");
        assertThat(SpendingMonths.spending(List.of(spend("shopping.clothing", "40.00")), Set.of()))
                .isEqualByComparingTo("0.00");
    }
}
