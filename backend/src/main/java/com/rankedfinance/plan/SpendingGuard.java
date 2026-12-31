package com.rankedfinance.plan;

import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.ranks.RankToday.Flows;
import com.rankedfinance.ranks.SpendingMonths;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * "Spend less than you bring in": found when spending passed earned income in each of the two
 * newest complete months. Pure. It reads what really came in, never the steady pay, and leaves out
 * the same income {@link FreeMoney} does.
 *
 * @param averageSpending the mean of the two months' spending
 * @param averageIncome the mean of the two months' earned income
 * @param monthlyGap how much more was spent than earned in an average month, always above 0
 * @param months the two months, oldest first
 * @param topCategories up to five, the biggest first, averaged over the two months
 */
public record SpendingGuard(
        BigDecimal averageSpending,
        BigDecimal averageIncome,
        BigDecimal monthlyGap,
        List<YearMonth> months,
        List<TopCategory> topCategories) {

    private static final int MOST_CATEGORIES = 5;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal ONE_CENT = new BigDecimal("0.01");

    public SpendingGuard {
        months = List.copyOf(months);
        topCategories = List.copyOf(topCategories);
    }

    /**
     * One of the biggest categories.
     *
     * @param name the category's name, or its key when the name wasn't given
     * @param sharePercent its whole-percent share of the average spending, 0 to 100
     */
    public record TopCategory(
            String key, String name, BigDecimal monthlyAmount, int sharePercent) {}

    /**
     * Empty unless both months are known, are in a row, and each went over.
     *
     * @param categoryNames names by key; empty for a caller that only needs to know if it triggers
     */
    public static Optional<SpendingGuard> detect(Flows flows, Map<String, String> categoryNames) {
        List<YearMonth> newestFirst = flows.spendingMonths();
        if (newestFirst.size() < 2) {
            return Optional.empty();
        }
        YearMonth last = newestFirst.get(0);
        YearMonth before = newestFirst.get(1);
        if (!last.minusMonths(1).equals(before)) {
            return Optional.empty();
        }
        Map<YearMonth, List<MonthTotal>> totals = flows.monthlyTotals();
        Map<YearMonth, BigDecimal> earned = FreeMoney.incomeByMonth(totals);
        List<YearMonth> months = List.of(before, last);
        List<BigDecimal> spending =
                months.stream()
                        .map(
                                m ->
                                        SpendingMonths.spending(
                                                totals.getOrDefault(m, List.of()), Set.of()))
                        .toList();
        List<BigDecimal> income =
                months.stream()
                        .map(m -> earned.getOrDefault(m, BigDecimal.ZERO).max(BigDecimal.ZERO))
                        .toList();
        for (int i = 0; i < months.size(); i++) {
            if (spending.get(i).compareTo(income.get(i)) <= 0) {
                return Optional.empty();
            }
        }
        BigDecimal averageSpending = SpendingMonths.average(spending, 2).orElseThrow();
        BigDecimal averageIncome = SpendingMonths.average(income, 2).orElseThrow();
        return Optional.of(
                new SpendingGuard(
                        averageSpending,
                        averageIncome,
                        // A gap of a cent can round away between the two averages.
                        averageSpending.subtract(averageIncome).max(ONE_CENT),
                        months,
                        topCategories(totals, months, averageSpending, categoryNames)));
    }

    private static List<TopCategory> topCategories(
            Map<YearMonth, List<MonthTotal>> totals,
            List<YearMonth> months,
            BigDecimal averageSpending,
            Map<String, String> names) {
        return CategorySpending.averages(totals, months).stream()
                .limit(MOST_CATEGORIES)
                .map(
                        c ->
                                new TopCategory(
                                        c.key(),
                                        names.getOrDefault(c.key(), c.key()),
                                        c.monthlyAverage(),
                                        share(c.monthlyAverage(), averageSpending)))
                .toList();
    }

    /** Capped at 100: another category's refund can leave one above everything spent. */
    private static int share(BigDecimal amount, BigDecimal all) {
        if (all.signum() == 0) {
            return 0;
        }
        return amount.multiply(HUNDRED)
                .divide(all, 0, RoundingMode.HALF_UP)
                .max(BigDecimal.ZERO)
                .min(HUNDRED)
                .intValueExact();
    }
}
