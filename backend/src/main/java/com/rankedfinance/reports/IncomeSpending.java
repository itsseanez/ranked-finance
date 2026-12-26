package com.rankedfinance.reports;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/**
 * Income against spending over a range: for every month, and split into {@code buckets} of the unit
 * that suits its length.
 */
public record IncomeSpending(
        List<Month> months,
        boolean noIncome,
        IncomeSpendingBuckets.Unit unit,
        List<IncomeSpendingBuckets.Bucket> buckets) {

    public record Month(
            YearMonth month,
            BigDecimal income,
            BigDecimal spending,
            BigDecimal saved,
            Integer savingsRate) {}
}
