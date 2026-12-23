package com.rankedfinance.reports;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/** Spending by group and category, against the previous period and a monthly average. */
public record SpendingReport(
        List<Line> groups,
        List<MonthRow> months,
        BigDecimal total,
        BigDecimal previousTotal,
        BigDecimal monthlyAverage) {

    public record Line(
            String key,
            BigDecimal amount,
            BigDecimal previous,
            BigDecimal monthlyAverage,
            List<Line> categories) {}

    public record MonthRow(YearMonth month, Map<String, BigDecimal> byGroup, BigDecimal total) {}
}
