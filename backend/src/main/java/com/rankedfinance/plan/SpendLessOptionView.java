package com.rankedfinance.plan;

import java.time.LocalDate;
import java.util.List;

/**
 * The whole amount by its target date, by spending less.
 *
 * @param monthlyReduction whole dollars a month
 * @param categories up to three to look at first, the biggest first; can be empty
 */
public record SpendLessOptionView(
        String monthlyReduction, LocalDate targetDate, List<CategorySpendView> categories) {}
