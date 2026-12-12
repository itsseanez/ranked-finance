package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SpendingMonthsTest {

    static final YearMonth CURRENT = YearMonth.of(2026, 12);

    /** The fewest months that make an average, from the shipped data (2). */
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
    void atMostTwelveNewestFirst() {
        List<YearMonth> months = SpendingMonths.eligible(CURRENT, LocalDate.of(2020, 1, 1), 12);
        assertThat(months).hasSize(12);
        assertThat(months.getFirst()).isEqualTo(YearMonth.of(2026, 11));
        assertThat(months.getLast()).isEqualTo(YearMonth.of(2025, 12));
        // Fourteen complete months of data: only the latest twelve are used.
        assertThat(SpendingMonths.eligible(CURRENT, LocalDate.of(2025, 10, 1), 12))
                .hasSize(12)
                .last()
                .isEqualTo(YearMonth.of(2025, 12));
    }

    @Test
    void noTransactionsMeansNoMonths() {
        assertThat(SpendingMonths.eligible(CURRENT, null, 6)).isEmpty();
    }

    @Test
    void averagesTheMonths() {
        Optional<BigDecimal> average =
                SpendingMonths.average(List.of(d("3000"), d("3100"), d("3200")), MIN);
        assertThat(average).contains(d("3100.00"));
        assertThat(average.get().scale()).isEqualTo(2);
    }

    @Test
    void anAnnualPremiumCountsInTheAverage() {
        List<BigDecimal> year = new ArrayList<>(Collections.nCopies(11, d("3000.00")));
        year.add(d("4200.00"));
        assertThat(SpendingMonths.average(year, MIN)).contains(d("3100.00"));
    }

    @Test
    void theAverageRoundsHalfEvenToCents() {
        // Exactly halfway between two cents: half-even picks the even one.
        assertThat(SpendingMonths.average(List.of(d("0.02"), d("0.03")), MIN)).contains(d("0.02"));
        assertThat(SpendingMonths.average(List.of(d("0.03"), d("0.04")), MIN)).contains(d("0.04"));
    }

    @Test
    void fewerThanTwoMonthsIsUnknown() {
        assertThat(SpendingMonths.average(List.of(d("1000")), MIN)).isEmpty();
        assertThat(SpendingMonths.average(List.of(), MIN)).isEmpty();
    }

    @Test
    void theFewestMonthsIsData() {
        List<BigDecimal> two = List.of(d("1000"), d("2000"));
        assertThat(SpendingMonths.average(two, 2)).contains(d("1500.00"));
        assertThat(SpendingMonths.average(two, 3)).isEmpty();
        assertThat(SpendingMonths.average(List.of(d("1000")), 1)).contains(d("1000.00"));
        // No months is never an average, whatever the data says.
        assertThat(SpendingMonths.average(List.of(), 0)).isEmpty();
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
