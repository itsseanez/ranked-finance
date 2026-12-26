package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReportMathTest {

    private static final YearMonth JAN = YearMonth.of(2026, 1);
    private static final YearMonth FEB = YearMonth.of(2026, 2);
    private static final YearMonth MAR = YearMonth.of(2026, 3);

    private static final Map<String, String> GROUPS = Map.of();

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static MonthCategoryTotal spend(YearMonth m, String key, String positiveSpend) {
        return new MonthCategoryTotal(m, key, CategoryKind.SPENDING, d(positiveSpend).negate());
    }

    private static MonthCategoryTotal income(YearMonth m, String key, String amount) {
        return new MonthCategoryTotal(m, key, CategoryKind.INCOME, d(amount));
    }

    private static BigDecimal sum(List<CashFlow.Flow> flows) {
        return flows.stream().map(CashFlow.Flow::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static void assertBalanced(CashFlow cf) {
        assertThat(sum(cf.sources())).isEqualByComparingTo(sum(cf.uses()));
    }

    @Test
    void cashFlowBalances() {
        var cf =
                ReportMath.cashFlow(
                        List.of(
                                income(JAN, "income.salary", "6000"),
                                spend(JAN, "food.groceries", "1500"),
                                spend(JAN, "housing.rent", "2500")),
                        Map.of(JAN, d("1500")),
                        GROUPS);
        assertThat(cf.income()).isEqualByComparingTo("6000");
        assertThat(cf.spending()).isEqualByComparingTo("4000");
        assertThat(cf.invested()).isEqualByComparingTo("1500");
        assertThat(cf.keptInCash()).isEqualByComparingTo("500");
        assertThat(cf.fromSavings()).isEqualByComparingTo("0");
        assertThat(cf.saved()).isEqualByComparingTo("2000");
        assertThat(cf.savingsRate()).isEqualTo(33);
        assertThat(cf.noIncome()).isFalse();
        assertThat(cf.uses().stream().map(CashFlow.Flow::key))
                .containsExactly("housing", "food", "invested", "kept_in_cash");
        assertBalanced(cf);
    }

    @Test
    void spendingAboveIncomeBalancesFromSavings() {
        var cf =
                ReportMath.cashFlow(
                        List.of(
                                income(JAN, "income.salary", "3000"),
                                spend(JAN, "housing.rent", "3800")),
                        Map.of(JAN, d("500")),
                        GROUPS);
        assertThat(cf.fromSavings()).isEqualByComparingTo("1300");
        assertThat(cf.keptInCash()).isEqualByComparingTo("0");
        assertThat(cf.uses().stream().map(CashFlow.Flow::key)).doesNotContain("kept_in_cash");
        assertThat(cf.sources().stream().map(CashFlow.Flow::key))
                .containsExactly("income.salary", "from_savings");
        assertBalanced(cf);
    }

    @Test
    void noIncomeFlagsTheSection() {
        var cf =
                ReportMath.cashFlow(List.of(spend(JAN, "food.groceries", "100")), Map.of(), GROUPS);
        assertThat(cf.noIncome()).isTrue();
        assertThat(cf.savingsRate()).isNull();
    }

    @Test
    void aNetRefundLowersSpendingAndIsNeverIncome() {
        var cf =
                ReportMath.cashFlow(
                        List.of(
                                income(JAN, "income.salary", "5000"),
                                spend(JAN, "food.groceries", "1000"),
                                spend(JAN, "shopping.clothes", "-200")),
                        Map.of(),
                        GROUPS);
        assertThat(cf.spending()).isEqualByComparingTo("800");
        assertThat(cf.income()).isEqualByComparingTo("5000");
        assertThat(cf.uses().stream().map(CashFlow.Flow::key)).doesNotContain("shopping");
        assertThat(cf.keptInCash()).isEqualByComparingTo("4200");
        assertThat(cf.sources().stream().map(CashFlow.Flow::key))
                .containsExactly("income.salary", "net_refunds");
        assertThat(cf.uses().stream().map(CashFlow.Flow::key))
                .containsExactly("food", "kept_in_cash");
        assertThat(sum(cf.sources())).isEqualByComparingTo("5200");
        assertBalanced(cf);
    }

    @Test
    void balancesWhenAnIncomeCategoryNetsNegative() {
        var cf =
                ReportMath.cashFlow(
                        List.of(
                                income(JAN, "income.salary", "5000"),
                                income(JAN, "income.refund_clawback", "-300"),
                                spend(JAN, "food.groceries", "1000")),
                        Map.of(),
                        GROUPS);
        assertThat(cf.income()).isEqualByComparingTo("4700");
        assertThat(cf.sources().stream().map(CashFlow.Flow::key)).containsExactly("income.salary");
        assertThat(cf.keptInCash()).isEqualByComparingTo("3700");
        assertThat(cf.uses().stream().map(CashFlow.Flow::key))
                .containsExactly("food", "kept_in_cash", "income_reversed");
        assertThat(cf.uses().get(2).amount()).isEqualByComparingTo("300");
        assertBalanced(cf);
    }

    @Test
    void balancesWhenSpendingAndIncomeBothDropLines() {
        var cf =
                ReportMath.cashFlow(
                        List.of(
                                income(JAN, "income.salary", "1000"),
                                income(JAN, "income.clawback", "-300"),
                                spend(JAN, "food.groceries", "900"),
                                spend(JAN, "shopping.clothes", "-200")),
                        Map.of(JAN, d("100")),
                        GROUPS);
        // income 700, spending 700, invested 100: from savings 100
        assertThat(cf.fromSavings()).isEqualByComparingTo("100");
        assertThat(cf.keptInCash()).isEqualByComparingTo("0");
        assertThat(cf.sources().stream().map(CashFlow.Flow::key))
                .containsExactly("income.salary", "net_refunds", "from_savings");
        assertThat(cf.sources().stream().map(CashFlow.Flow::amount))
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(d("1000"), d("200"), d("100"));
        assertThat(cf.uses().stream().map(CashFlow.Flow::key))
                .containsExactly("food", "invested", "income_reversed");
        assertThat(cf.uses().stream().map(CashFlow.Flow::amount))
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(d("900"), d("100"), d("300"));
        assertBalanced(cf);
    }

    @Test
    void spendingComparesWithPreviousAndAverage() {
        var current =
                List.of(
                        spend(MAR, "food.groceries", "300"),
                        spend(MAR, "food.dining", "100"),
                        spend(MAR, "housing.rent", "1000"));
        var previous = List.of(spend(FEB, "food.groceries", "250"));
        var window =
                List.of(
                        spend(JAN, "food.groceries", "200"),
                        spend(FEB, "food.groceries", "250"),
                        spend(MAR, "food.groceries", "300"),
                        spend(MAR, "food.dining", "100"),
                        spend(MAR, "housing.rent", "1000"));
        var r = ReportMath.spending(current, previous, window, 3, GROUPS);

        assertThat(r.total()).isEqualByComparingTo("1400");
        assertThat(r.previousTotal()).isEqualByComparingTo("250");
        assertThat(r.monthlyAverage()).isEqualByComparingTo("616.67");
        assertThat(r.groups().stream().map(SpendingReport.Line::key))
                .containsExactly("housing", "food");
        var food = r.groups().get(1);
        assertThat(food.amount()).isEqualByComparingTo("400");
        assertThat(food.previous()).isEqualByComparingTo("250");
        assertThat(food.monthlyAverage()).isEqualByComparingTo("283.33");
        assertThat(food.categories().stream().map(SpendingReport.Line::key))
                .containsExactly("food.groceries", "food.dining");
        var groceries = food.categories().get(0);
        assertThat(groceries.amount()).isEqualByComparingTo("300");
        assertThat(groceries.previous()).isEqualByComparingTo("250");
        assertThat(groceries.monthlyAverage()).isEqualByComparingTo("250");
        assertThat(r.months()).hasSize(1);
        assertThat(r.months().get(0).byGroup().get("food")).isEqualByComparingTo("400");
        assertThat(r.months().get(0).total()).isEqualByComparingTo("1400");
    }

    @Test
    void averageNeedsTwoMonths() {
        var one = List.of(spend(MAR, "food.groceries", "300"));
        var r = ReportMath.spending(one, List.of(), one, 1, GROUPS);
        assertThat(r.monthlyAverage()).isNull();
        assertThat(r.groups().get(0).monthlyAverage()).isNull();
    }

    @Test
    void incomeSpendingFillsEmptyMonths() {
        var r =
                ReportMath.incomeSpending(
                        List.of(
                                income(JAN, "income.salary", "3000"),
                                spend(JAN, "food.groceries", "1000"),
                                spend(MAR, "food.groceries", "50")),
                        List.of(JAN, FEB, MAR),
                        IncomeSpendingBuckets.Unit.MONTH,
                        List.of());
        assertThat(r.months()).hasSize(3);
        var jan = r.months().get(0);
        assertThat(jan.saved()).isEqualByComparingTo("2000");
        assertThat(jan.savingsRate()).isEqualTo(67);
        var feb = r.months().get(1);
        assertThat(feb.income()).isEqualByComparingTo("0");
        assertThat(feb.spending()).isEqualByComparingTo("0");
        assertThat(feb.savingsRate()).isNull();
        assertThat(r.months().get(2).savingsRate()).isNull();
        assertThat(r.noIncome()).isFalse();
    }

    @Test
    void emptyRangeGivesEmptySections() {
        var cf = ReportMath.cashFlow(List.of(), Map.of(), GROUPS);
        assertThat(cf.sources()).isEmpty();
        assertThat(cf.uses()).isEmpty();
        assertThat(cf.noIncome()).isTrue();
        assertThat(cf.savingsRate()).isNull();
        assertThat(cf.saved()).isEqualByComparingTo("0");

        var sp = ReportMath.spending(List.of(), List.of(), List.of(), 0, GROUPS);
        assertThat(sp.groups()).isEmpty();
        assertThat(sp.months()).isEmpty();
        assertThat(sp.total()).isEqualByComparingTo("0");
        assertThat(sp.monthlyAverage()).isNull();

        var is =
                ReportMath.incomeSpending(
                        List.of(), List.of(), IncomeSpendingBuckets.Unit.DAY, List.of());
        assertThat(is.months()).isEmpty();
        assertThat(is.noIncome()).isTrue();
    }
}
