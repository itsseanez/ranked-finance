package com.rankedfinance.reports;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/** Income against spending for every month in a range. */
public record IncomeSpending(List<Month> months, boolean noIncome) {

    public record Month(
            YearMonth month,
            BigDecimal income,
            BigDecimal spending,
            BigDecimal saved,
            Integer savingsRate) {}
}
