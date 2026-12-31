package com.rankedfinance.reports;

import com.rankedfinance.categories.TagChip;
import com.rankedfinance.categories.TagView;
import com.rankedfinance.reports.ReportResponse.IncomeView;
import com.rankedfinance.reports.ReportResponse.SpendingView;
import com.rankedfinance.reports.ReportTotals.DateSpan;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * One tag's page. Money is a decimal string (ADR 0017); spending is positive, and transfers and
 * pending transactions with the tag never count. {@code firstDate} and {@code lastDate} are the
 * tag's first and last counted transactions in the view; with none, both are null, as are {@code
 * spending} and {@code income}, and {@code monthlyTrend} is empty. Everything runs from {@code
 * firstDate} to {@code today}.
 */
public record TagReportResponse(
        TagChip tag,
        String currency,
        LocalDate today,
        LocalDate firstDate,
        LocalDate lastDate,
        TagTotals thisMonth,
        TagTotals thisYear,
        TagTotals sinceFirst,
        List<TagMonth> monthlyTrend,
        SpendingView spending,
        IncomeView income) {

    /** {@code net} is income minus spending; {@code count} the transactions behind the two. */
    public record TagTotals(String spending, String income, String net, int count) {}

    /** {@code month} is {@code YYYY-MM}. */
    public record TagMonth(String month, String spending, String income, String net) {}

    static TagReportResponse empty(TagView tag, String currency, LocalDate today) {
        TagTotals none = new TagTotals("0.00", "0.00", "0.00", 0);
        return new TagReportResponse(
                chip(tag), currency, today, null, null, none, none, none, List.of(), null, null);
    }

    static TagReportResponse of(
            TagView tag,
            String currency,
            LocalDate today,
            DateSpan span,
            IncomeSpending months,
            Map<YearMonth, Integer> counts,
            SpendingView spending,
            IncomeView income) {
        YearMonth thisMonth = YearMonth.from(today);
        return new TagReportResponse(
                chip(tag),
                currency,
                today,
                span.first(),
                span.last(),
                totals(months, counts, thisMonth::equals),
                totals(months, counts, m -> m.getYear() == thisMonth.getYear()),
                totals(months, counts, m -> true),
                months.months().stream()
                        .map(
                                m ->
                                        new TagMonth(
                                                m.month().toString(),
                                                ReportResponse.money(m.spending()),
                                                ReportResponse.money(m.income()),
                                                ReportResponse.money(m.saved())))
                        .toList(),
                spending,
                income);
    }

    private static TagTotals totals(
            IncomeSpending months, Map<YearMonth, Integer> counts, Predicate<YearMonth> include) {
        BigDecimal spending = BigDecimal.ZERO;
        BigDecimal income = BigDecimal.ZERO;
        int count = 0;
        for (IncomeSpending.Month m : months.months()) {
            if (include.test(m.month())) {
                spending = spending.add(m.spending());
                income = income.add(m.income());
                count += counts.getOrDefault(m.month(), 0);
            }
        }
        return new TagTotals(
                ReportResponse.money(spending),
                ReportResponse.money(income),
                ReportResponse.money(income.subtract(spending)),
                count);
    }

    private static TagChip chip(TagView tag) {
        return new TagChip(tag.id(), tag.name(), tag.color());
    }
}
