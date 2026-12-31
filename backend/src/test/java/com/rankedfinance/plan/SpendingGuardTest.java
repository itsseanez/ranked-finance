package com.rankedfinance.plan;

import static com.rankedfinance.categories.CategoryKind.INCOME;
import static com.rankedfinance.categories.CategoryKind.SPENDING;
import static com.rankedfinance.categories.CategoryKind.TRANSFER;
import static com.rankedfinance.plan.PlanRoutes.d;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.plan.SpendingGuard.TopCategory;
import com.rankedfinance.ranks.RankToday.Flows;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SpendingGuardTest {

    static final YearMonth SEP = YearMonth.of(2026, 9);
    static final YearMonth OCT = YearMonth.of(2026, 10);
    static final YearMonth NOV = YearMonth.of(2026, 11);

    private static MonthTotal total(String key, CategoryKind kind, String amount) {
        return new MonthTotal(key, kind, d(amount));
    }

    private static MonthTotal spent(String key, String amount) {
        return total(key, SPENDING, "-" + amount);
    }

    private static MonthTotal paid(String amount) {
        return total("income.paycheck", INCOME, amount);
    }

    private static List<MonthTotal> month(String income, String spending) {
        return List.of(paid(income), spent("food.groceries", spending));
    }

    private static Optional<SpendingGuard> detect(
            List<YearMonth> months, Map<YearMonth, List<MonthTotal>> totals) {
        return SpendingGuard.detect(
                new Flows(BigDecimal.ZERO, BigDecimal.ZERO, months, totals), Map.of());
    }

    @Test
    void twoMonthsInARowOverIncomeTrigger() {
        SpendingGuard guard =
                detect(
                                List.of(NOV, OCT, SEP),
                                Map.of(
                                        NOV, month("3000.00", "3400.00"),
                                        OCT, month("3100.00", "3200.01"),
                                        SEP, month("9000.00", "10.00")))
                        .orElseThrow();

        // September isn't part of it. 3,300.005 rounds to the even cent.
        assertThat(guard.averageSpending()).isEqualTo(d("3300.00"));
        assertThat(guard.averageIncome()).isEqualTo(d("3050.00"));
        assertThat(guard.monthlyGap()).isEqualTo(d("250.00"));
        assertThat(guard.months()).containsExactly(OCT, NOV);
    }

    @Test
    void oneMonthOverIncomeDoesNot() {
        var over = month("3000.00", "3400.00");
        var under = month("3000.00", "2900.00");

        assertThat(detect(List.of(NOV, OCT), Map.of(NOV, over, OCT, under))).isEmpty();
        assertThat(detect(List.of(NOV, OCT), Map.of(NOV, under, OCT, over))).isEmpty();
    }

    @Test
    void spendingExactlyWhatCameInDoesNot() {
        assertThat(
                        detect(
                                List.of(NOV, OCT),
                                Map.of(
                                        NOV, month("3000.00", "3000.00"),
                                        OCT, month("3000.00", "3400.00"))))
                .isEmpty();
    }

    @Test
    void theTwoMonthsMustBeInARow() {
        var over = month("3000.00", "3400.00");

        assertThat(detect(List.of(NOV, SEP), Map.of(NOV, over, SEP, over))).isEmpty();
    }

    @Test
    void oneMonthOfHistoryIsNotEnough() {
        assertThat(detect(List.of(NOV), Map.of(NOV, month("3000.00", "3400.00")))).isEmpty();
        assertThat(detect(List.of(), Map.of())).isEmpty();
    }

    @Test
    void onlyEarnedIncomeCounts() {
        List<MonthTotal> month =
                List.of(
                        paid("3000.00"),
                        total("income.interest", INCOME, "500.00"),
                        total("income.dividends", INCOME, "500.00"),
                        total("income.tax_refund", INCOME, "500.00"),
                        total("transfer.investment", TRANSFER, "-900.00"),
                        spent("food.groceries", "3200.00"));

        SpendingGuard guard = detect(List.of(NOV, OCT), Map.of(NOV, month, OCT, month)).get();

        assertThat(guard.averageIncome()).isEqualTo(d("3000.00"));
        assertThat(guard.monthlyGap()).isEqualTo(d("200.00"));
    }

    @Test
    void monthsWithNoIncomeCountAsZero() {
        List<MonthTotal> noPay = List.of(spent("food.groceries", "100.00"));
        // A clawed-back paycheck isn't less than nothing coming in.
        List<MonthTotal> negative = List.of(paid("-50.00"), spent("food.groceries", "100.00"));

        SpendingGuard guard =
                detect(List.of(NOV, OCT), Map.of(NOV, noPay, OCT, negative)).orElseThrow();

        assertThat(guard.averageIncome()).isEqualTo(d("0.00"));
        assertThat(guard.monthlyGap()).isEqualTo(d("100.00"));
        assertThat(detect(List.of(NOV, OCT), Map.of())).isEmpty();
    }

    @Test
    void theGapIsNeverRoundedAwayToNothing() {
        // Averages of 0.025 and 0.015 both round to 0.02.
        SpendingGuard guard =
                detect(
                                List.of(NOV, OCT),
                                Map.of(NOV, month("0.02", "0.03"), OCT, month("0.01", "0.02")))
                        .orElseThrow();

        assertThat(guard.monthlyGap()).isEqualTo(d("0.01"));
    }

    @Test
    void theFiveBiggestCategoriesLeadLargestFirst() {
        List<MonthTotal> november =
                List.of(
                        paid("1000.00"),
                        spent("housing.rent", "1500.00"),
                        spent("food.restaurants", "400.00"),
                        spent("transport.gas", "100.00"),
                        spent("shopping.general", "100.00"),
                        spent("food.coffee", "50.00"),
                        spent("health.fitness", "10.00"),
                        // Refunded in full over the two months, so it isn't spending.
                        spent("shopping.clothing", "300.00"));
        List<MonthTotal> october =
                List.of(
                        paid("1000.00"),
                        spent("housing.rent", "1500.00"),
                        spent("food.restaurants", "200.01"),
                        spent("transport.gas", "100.00"),
                        spent("shopping.general", "100.00"),
                        spent("food.coffee", "50.00"),
                        spent("health.fitness", "10.00"),
                        total("shopping.clothing", SPENDING, "300.00"));

        SpendingGuard guard =
                SpendingGuard.detect(
                                new Flows(
                                        BigDecimal.ZERO,
                                        BigDecimal.ZERO,
                                        List.of(NOV, OCT),
                                        Map.of(NOV, november, OCT, october)),
                                Map.of("housing.rent", "Rent", "food.restaurants", "Restaurants"))
                        .orElseThrow();

        // November is 2,460.00 and October 1,660.01.
        assertThat(guard.averageSpending()).isEqualTo(d("2060.00"));
        // Equal amounts go by key, and a category with no name shows its key.
        assertThat(guard.topCategories())
                .containsExactly(
                        new TopCategory("housing.rent", "Rent", d("1500.00"), 73),
                        new TopCategory("food.restaurants", "Restaurants", d("300.00"), 15),
                        new TopCategory("shopping.general", "shopping.general", d("100.00"), 5),
                        new TopCategory("transport.gas", "transport.gas", d("100.00"), 5),
                        new TopCategory("food.coffee", "food.coffee", d("50.00"), 2));
    }

    @Test
    void aShareNeverPassesAHundred() {
        // Another category's refund makes the rent more than everything spent.
        List<MonthTotal> month =
                List.of(
                        spent("housing.rent", "1000.00"),
                        total("shopping.general", SPENDING, "400.00"));

        SpendingGuard guard = detect(List.of(NOV, OCT), Map.of(NOV, month, OCT, month)).get();

        assertThat(guard.averageSpending()).isEqualTo(d("600.00"));
        assertThat(guard.topCategories())
                .containsExactly(
                        new TopCategory("housing.rent", "housing.rent", d("1000.00"), 100));
    }
}
