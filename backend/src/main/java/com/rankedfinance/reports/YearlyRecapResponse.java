package com.rankedfinance.reports;

import static com.rankedfinance.reports.ReportResponse.money;

import com.rankedfinance.ranks.LegendProgress;
import com.rankedfinance.reports.RecapViews.RecapNetWorthView;
import com.rankedfinance.reports.RecapViews.RecapSummaryView;
import com.rankedfinance.reports.RecapViews.RecapTag;
import com.rankedfinance.reports.ReportRankLine.RankLineView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * One year's recap: a whole calendar year, or with {@code yearToDate} January 1 to {@code today}.
 * {@code previousFrom} and {@code previousTo} are the days it is compared with (for a year to date,
 * the same days of last year), null when there is no data that old. {@code previousYear} and {@code
 * nextYear} are the neighboring recaps, or null. {@code rankAtStart} is the household's rank on
 * January 1. {@code bestMonth} and {@code worstMonth} ({@code YYYY-MM}) are the complete months
 * with the highest and lowest savings rate, or null when too few had income.
 */
public record YearlyRecapResponse(
        int year,
        boolean yearToDate,
        LocalDate from,
        LocalDate to,
        LocalDate today,
        String currency,
        LocalDate previousFrom,
        LocalDate previousTo,
        Integer previousYear,
        Integer nextYear,
        String rankAtStart,
        RankLineView rank,
        RecapSummaryView summary,
        RecapNetWorthView netWorth,
        RecapLegendView legend,
        List<RecapGroupLine> groups,
        List<RecapMonth> months,
        String bestMonth,
        String worstMonth,
        List<RecapTag> tags) {

    /**
     * {@code previous} and {@code change} are null with no earlier year; {@code percentChange} also
     * when the group had no spending then; {@code share} for a group with no spending now.
     */
    public record RecapGroupLine(
            String key,
            String amount,
            String previous,
            String change,
            Integer percentChange,
            Integer share) {

        static RecapGroupLine of(RecapMath.GroupLine g) {
            return new RecapGroupLine(
                    g.key(),
                    money(g.amount()),
                    money(g.previous()),
                    money(g.change()),
                    g.percentChange(),
                    g.share());
        }
    }

    /**
     * One month of the year. {@code complete} is false for the month still going, and {@code
     * hasRecap} true for a complete month since the first data.
     */
    public record RecapMonth(
            String month,
            String income,
            String spending,
            String saved,
            Integer savingsRate,
            boolean complete,
            boolean hasRecap) {}

    /**
     * What Legend counted on one day and how many years of spending it covers, always the
     * household's. {@code assets} is null when no account had a balance that day; the other two
     * also when there was too little spending history.
     */
    public record RecapLegendPoint(
            LocalDate date, String assets, String yearlySpending, String yearsCovered) {

        static RecapLegendPoint of(LegendProgress p) {
            return new RecapLegendPoint(
                    p.date(),
                    money(p.assets()),
                    money(p.yearlySpending()),
                    years(p.yearsCovered()));
        }
    }

    /** {@code yearsChange} is null unless both ends are known. */
    public record RecapLegendView(
            RecapLegendPoint start, RecapLegendPoint end, String yearsChange, int targetYears) {

        static RecapLegendView of(LegendProgress start, LegendProgress end) {
            BigDecimal change =
                    start.yearsCovered() == null || end.yearsCovered() == null
                            ? null
                            : end.yearsCovered().subtract(start.yearsCovered());
            return new RecapLegendView(
                    RecapLegendPoint.of(start),
                    RecapLegendPoint.of(end),
                    years(change),
                    end.targetYears());
        }
    }

    private static String years(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
