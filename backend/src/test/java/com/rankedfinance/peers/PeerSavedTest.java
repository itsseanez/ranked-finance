package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** "Spent less than you brought in" over the window: income plus spending (negative). */
class PeerSavedTest {

    private static final YearMonth M = YearMonth.of(2026, 9);
    private static final List<YearMonth> WINDOW = List.of(M.minusMonths(1), M);

    private static MonthTotal t(String key, CategoryKind kind, String amount) {
        return new MonthTotal(key, kind, new BigDecimal(amount));
    }

    private static Optional<Boolean> spentLess(MonthTotal... rows) {
        return PeerSaved.spentLess(Map.of(M, List.of(rows)), WINDOW);
    }

    @Test
    void incomeAboveSpendingIsYes() {
        assertThat(
                        spentLess(
                                t("income.paycheck", CategoryKind.INCOME, "3000.00"),
                                t("food.groceries", CategoryKind.SPENDING, "-2000.00")))
                .contains(true);
    }

    @Test
    void spendingAboveIncomeIsNo() {
        assertThat(
                        spentLess(
                                t("income.paycheck", CategoryKind.INCOME, "2000.00"),
                                t("food.groceries", CategoryKind.SPENDING, "-2000.01")))
                .contains(false);
    }

    // Spending exactly what came in is even: neither "less" nor "more".
    @Test
    void exactTieHasNoAnswer() {
        assertThat(
                        spentLess(
                                t("income.paycheck", CategoryKind.INCOME, "2000.00"),
                                t("food.groceries", CategoryKind.SPENDING, "-2000.00")))
                .isEmpty();
    }

    // No income and no spending (transfers only) has nothing to answer.
    @Test
    void noIncomeNoSpendingHasNoAnswer() {
        assertThat(spentLess()).isEmpty();
        assertThat(spentLess(t("transfer.savings", CategoryKind.TRANSFER, "-500.00"))).isEmpty();
    }

    @Test
    void transfersIgnored() {
        assertThat(
                        spentLess(
                                t("income.paycheck", CategoryKind.INCOME, "1000.00"),
                                t("food.groceries", CategoryKind.SPENDING, "-900.00"),
                                t("transfer.savings", CategoryKind.TRANSFER, "-5000.00")))
                .contains(true);
    }

    @Test
    void refundsReduceSpending() {
        assertThat(
                        spentLess(
                                t("income.paycheck", CategoryKind.INCOME, "1000.00"),
                                t("shopping.clothing", CategoryKind.SPENDING, "-1100.00"),
                                t("shopping.home", CategoryKind.SPENDING, "200.00")))
                .contains(true);
    }
}
