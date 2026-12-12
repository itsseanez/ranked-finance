package com.rankedfinance.plan;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.ranks.SpendingMonths;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Money free for your plan each month: average income minus average expenses over the eligible
 * months. Pure.
 */
public record FreeMoney(BigDecimal income, BigDecimal expenses, BigDecimal free, int months) {

    /** Income that isn't earnings: left out of what you can put toward the plan. */
    static final Set<String> NOT_EARNED_INCOME =
            Set.of("income.interest", "income.dividends", "income.tax_refund");

    /** Each month's earned income, from the month totals. A month with no income is absent. */
    public static Map<YearMonth, BigDecimal> incomeByMonth(
            Map<YearMonth, List<MonthTotal>> totals) {
        Map<YearMonth, BigDecimal> income = new TreeMap<>();
        totals.forEach(
                (month, rows) -> {
                    BigDecimal sum =
                            rows.stream()
                                    .filter(t -> t.kind() == CategoryKind.INCOME)
                                    .filter(t -> !NOT_EARNED_INCOME.contains(t.categoryKey()))
                                    .map(MonthTotal::amount)
                                    .reduce(BigDecimal.ZERO, BigDecimal::add);
                    if (sum.signum() != 0) {
                        income.put(month, sum);
                    }
                });
        return income;
    }

    /** Empty with fewer than {@code minMonths} eligible months. A month with no income is 0. */
    public static Optional<FreeMoney> of(
            List<YearMonth> eligible,
            Map<YearMonth, BigDecimal> income,
            Map<YearMonth, List<MonthTotal>> totals,
            int minMonths) {
        Optional<BigDecimal> averageIncome =
                SpendingMonths.average(
                        eligible.stream()
                                .map(m -> income.getOrDefault(m, BigDecimal.ZERO))
                                .toList(),
                        minMonths);
        Optional<BigDecimal> averageExpenses =
                SpendingMonths.average(
                        eligible.stream()
                                .map(
                                        m ->
                                                SpendingMonths.spending(
                                                        totals.getOrDefault(m, List.of()),
                                                        Set.of()))
                                .toList(),
                        minMonths);
        if (averageIncome.isEmpty() || averageExpenses.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal in = averageIncome.get();
        BigDecimal out = averageExpenses.get();
        return Optional.of(new FreeMoney(in, out, in.subtract(out), eligible.size()));
    }
}
