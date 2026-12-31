package com.rankedfinance.plan;

import java.util.List;

/**
 * What the step "spend less than you bring in" shows. Money crosses as decimal strings.
 *
 * @param monthlyGap how much more was spent than earned in an average month, above 0
 * @param averageIncome average earned income over {@code months}, without interest, dividends, and
 *     tax refunds
 * @param averageExpenses average spending over {@code months}
 * @param months the two months read, as {@code YYYY-MM}, oldest first
 * @param topCategories up to five, the biggest first
 */
public record SpendingGuardView(
        String monthlyGap,
        String averageIncome,
        String averageExpenses,
        List<String> months,
        List<CategoryAmountView> topCategories) {}
