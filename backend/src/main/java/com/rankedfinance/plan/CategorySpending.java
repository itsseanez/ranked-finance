package com.rankedfinance.plan;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What one spending category comes to in an average month, as a positive number. Pure.
 *
 * @param key the category's key, such as {@code food.restaurants}
 */
record CategorySpending(String key, BigDecimal monthlyAverage) {

    private static final Comparator<CategorySpending> BIGGEST_FIRST =
            Comparator.comparing(CategorySpending::monthlyAverage)
                    .reversed()
                    .thenComparing(CategorySpending::key);

    /**
     * Each spending category's mean over {@code months} (to cents, half-even), biggest first, equal
     * ones by key. Refunds are netted, a month without the category counts as 0, and a category
     * that comes to nothing is left out. {@code months} must not be empty.
     */
    static List<CategorySpending> averages(
            Map<YearMonth, List<MonthTotal>> totals, List<YearMonth> months) {
        Map<String, BigDecimal> net = new HashMap<>();
        for (YearMonth month : months) {
            for (MonthTotal total : totals.getOrDefault(month, List.of())) {
                if (total.kind() == CategoryKind.SPENDING) {
                    net.merge(total.categoryKey(), total.amount().negate(), BigDecimal::add);
                }
            }
        }
        BigDecimal count = BigDecimal.valueOf(months.size());
        return net.entrySet().stream()
                .map(
                        e ->
                                new CategorySpending(
                                        e.getKey(),
                                        e.getValue().divide(count, 2, RoundingMode.HALF_EVEN)))
                .filter(c -> c.monthlyAverage().signum() > 0)
                .sorted(BIGGEST_FIRST)
                .toList();
    }
}
