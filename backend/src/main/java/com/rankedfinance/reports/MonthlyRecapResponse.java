package com.rankedfinance.reports;

import static com.rankedfinance.reports.ReportResponse.money;

import com.rankedfinance.categories.TransactionRow;
import com.rankedfinance.reports.RecapViews.RecapNetWorthView;
import com.rankedfinance.reports.RecapViews.RecapSummaryView;
import com.rankedfinance.reports.RecapViews.RecapTag;
import com.rankedfinance.reports.ReportRankLine.RankLineView;
import java.time.LocalDate;
import java.util.List;

/**
 * One complete month's recap. {@code month}, {@code previousMonth}, and {@code nextMonth} are
 * {@code YYYY-MM}; the last two are null at either end of the recaps. {@code rank} is always the
 * household's: the rank held at the month's end and the changes inside it. {@code netWorth} is null
 * with no balances that month. {@code averageMonths} is how many complete months the averages
 * cover; with fewer than two, every average is null and {@code biggestChanges} is empty.
 */
public record MonthlyRecapResponse(
        String month,
        LocalDate from,
        LocalDate to,
        LocalDate today,
        String currency,
        String previousMonth,
        String nextMonth,
        RankLineView rank,
        RecapSummaryView summary,
        RecapNetWorthView netWorth,
        int averageMonths,
        List<RecapCategoryLine> topCategories,
        List<RecapCategoryChange> biggestChanges,
        List<TransactionRow> largestTransactions,
        List<RecapTag> tags) {

    /** {@code previous} is null with no earlier month; the last two with no average. */
    public record RecapCategoryLine(
            String key,
            String groupKey,
            String amount,
            String previous,
            String monthlyAverage,
            String changeFromAverage) {

        static RecapCategoryLine of(RecapMath.CategoryLine c) {
            return new RecapCategoryLine(
                    c.key(),
                    c.groupKey(),
                    money(c.amount()),
                    money(c.previous()),
                    money(c.monthlyAverage()),
                    money(c.changeFromAverage()));
        }
    }

    /** {@code percentChange} is null when the average isn't above zero (a new category). */
    public record RecapCategoryChange(
            String key,
            String groupKey,
            String amount,
            String monthlyAverage,
            String change,
            Integer percentChange) {

        static RecapCategoryChange of(RecapMath.CategoryChange c) {
            return new RecapCategoryChange(
                    c.key(),
                    c.groupKey(),
                    money(c.amount()),
                    money(c.monthlyAverage()),
                    money(c.change()),
                    c.percentChange());
        }
    }
}
