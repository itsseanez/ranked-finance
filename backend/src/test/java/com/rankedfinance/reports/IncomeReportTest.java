package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IncomeReportTest {

    private static BigDecimal sum(Iterable<BigDecimal> values) {
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal v : values) {
            total = total.add(v);
        }
        return total;
    }

    @Test
    void fromDaysBuildsDayAndWeekBucketsWithFutureNulls() {
        ReportRange month =
                new ReportRange(
                        "this_month", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10));
        var rows =
                List.of(
                        new ReportTotals.IncomeDayRow(
                                LocalDate.of(2026, 12, 1),
                                "income.paycheck",
                                "ACME",
                                "Acme",
                                new BigDecimal("2000.00"),
                                1),
                        new ReportTotals.IncomeDayRow(
                                LocalDate.of(2026, 12, 5),
                                "income.interest",
                                null,
                                null,
                                new BigDecimal("15.25"),
                                1));

        IncomeReport daily = IncomeReport.fromDays(month, rows);

        assertThat(daily.unit()).isEqualTo(IncomeSpendingBuckets.Unit.DAY);
        assertThat(daily.total()).isEqualByComparingTo("2015.25");
        assertThat(daily.buckets()).hasSize(31);
        assertThat(daily.buckets().get(0).start()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(daily.buckets().get(0).total()).isEqualByComparingTo("2000.00");
        assertThat(daily.buckets().get(0).byCategory())
                .containsEntry("income.paycheck", new BigDecimal("2000.00"));
        assertThat(daily.buckets().get(0).byPayer())
                .containsEntry("ACME", new BigDecimal("2000.00"));
        assertThat(daily.buckets().get(4).byPayer())
                .containsEntry(IncomeReport.NO_PAYER_KEY, new BigDecimal("15.25"));
        assertThat(daily.buckets().get(10).total()).isNull();
        assertThat(daily.buckets().get(10).byCategory()).isNull();
        assertThat(daily.buckets().get(10).byPayer()).isNull();

        ReportRange quarter =
                new ReportRange(
                        "this_quarter", LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 14));
        var qRows =
                List.of(
                        new ReportTotals.IncomeDayRow(
                                LocalDate.of(2026, 10, 2),
                                "income.paycheck",
                                "ACME",
                                "Acme",
                                new BigDecimal("1000.00"),
                                1),
                        new ReportTotals.IncomeDayRow(
                                LocalDate.of(2026, 10, 5),
                                "income.paycheck",
                                "ACME",
                                "Acme",
                                new BigDecimal("1000.00"),
                                1));
        IncomeReport weekly = IncomeReport.fromDays(quarter, qRows);
        assertThat(weekly.unit()).isEqualTo(IncomeSpendingBuckets.Unit.WEEK);
        // Oct 1 2026 is Thursday: first week is Oct 1..Oct 4, second is Oct 5..Oct 11.
        assertThat(weekly.buckets().get(0).start()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(weekly.buckets().get(0).end()).isEqualTo(LocalDate.of(2026, 10, 4));
        assertThat(weekly.buckets().get(0).total()).isEqualByComparingTo("1000.00");
        assertThat(weekly.buckets().get(1).start()).isEqualTo(LocalDate.of(2026, 10, 5));
        assertThat(weekly.buckets().get(1).end()).isEqualTo(LocalDate.of(2026, 10, 11));
        assertThat(weekly.buckets().get(1).total()).isEqualByComparingTo("1000.00");
        assertThat(weekly.buckets().get(3).total()).isNull();
    }

    @Test
    void fromMonthsBuildsMonthAndYearBuckets() {
        ReportRange ytd =
                new ReportRange("ytd", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 15));
        var cats =
                List.of(
                        new MonthCategoryTotal(
                                YearMonth.of(2026, 1),
                                "income.paycheck",
                                CategoryKind.INCOME,
                                new BigDecimal("3000.00")),
                        new MonthCategoryTotal(
                                YearMonth.of(2026, 3),
                                "income.interest",
                                CategoryKind.INCOME,
                                new BigDecimal("20.00")));
        var payers =
                List.of(
                        new ReportTotals.IncomePayerMonthRow(
                                YearMonth.of(2026, 1),
                                "ACME",
                                "Acme",
                                new BigDecimal("3000.00"),
                                1),
                        new ReportTotals.IncomePayerMonthRow(
                                YearMonth.of(2026, 3), null, null, new BigDecimal("20.00"), 1));

        IncomeReport monthly = IncomeReport.fromMonths(ytd, cats, payers);
        assertThat(monthly.unit()).isEqualTo(IncomeSpendingBuckets.Unit.MONTH);
        assertThat(monthly.buckets()).hasSize(3);
        assertThat(monthly.buckets().get(2).end()).isEqualTo(LocalDate.of(2026, 3, 15));
        assertThat(monthly.total()).isEqualByComparingTo("3020.00");

        ReportRange multiYear =
                new ReportRange(
                        "custom:2022-06-15..2026-03-10",
                        LocalDate.of(2022, 6, 15),
                        LocalDate.of(2026, 3, 10));
        var yCats =
                List.of(
                        new MonthCategoryTotal(
                                YearMonth.of(2022, 7),
                                "income.paycheck",
                                CategoryKind.INCOME,
                                new BigDecimal("1000.00")),
                        new MonthCategoryTotal(
                                YearMonth.of(2026, 2),
                                "income.paycheck",
                                CategoryKind.INCOME,
                                new BigDecimal("2000.00")));
        var yPayers =
                List.of(
                        new ReportTotals.IncomePayerMonthRow(
                                YearMonth.of(2022, 7),
                                "ACME",
                                "Acme",
                                new BigDecimal("1000.00"),
                                1),
                        new ReportTotals.IncomePayerMonthRow(
                                YearMonth.of(2026, 2),
                                "ACME",
                                "Acme",
                                new BigDecimal("2000.00"),
                                1));
        IncomeReport yearly = IncomeReport.fromMonths(multiYear, yCats, yPayers);
        assertThat(yearly.unit()).isEqualTo(IncomeSpendingBuckets.Unit.YEAR);
        assertThat(yearly.buckets()).hasSize(5);
        assertThat(yearly.buckets().get(0).start()).isEqualTo(LocalDate.of(2022, 6, 15));
        assertThat(yearly.buckets().get(0).end()).isEqualTo(LocalDate.of(2022, 12, 31));
        assertThat(yearly.buckets().get(4).start()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(yearly.buckets().get(4).end()).isEqualTo(LocalDate.of(2026, 3, 10));
        assertThat(yearly.total()).isEqualByComparingTo("3000.00");
    }

    @Test
    void byCategoryByPayerAndBucketsAllAddUpToNetTotalIncludingNegativesAndNoPayer() {
        ReportRange range =
                new ReportRange(
                        "custom:2026-10-01..2026-11-30",
                        LocalDate.of(2026, 10, 1),
                        LocalDate.of(2026, 11, 30));
        var cats =
                List.of(
                        new MonthCategoryTotal(
                                YearMonth.of(2026, 10),
                                "income.paycheck",
                                CategoryKind.INCOME,
                                new BigDecimal("5000.00")),
                        new MonthCategoryTotal(
                                YearMonth.of(2026, 10),
                                "income.interest",
                                CategoryKind.INCOME,
                                new BigDecimal("50.00")),
                        new MonthCategoryTotal(
                                YearMonth.of(2026, 11),
                                "income.other",
                                CategoryKind.INCOME,
                                new BigDecimal("-300.00")));
        var payers =
                List.of(
                        new ReportTotals.IncomePayerMonthRow(
                                YearMonth.of(2026, 10),
                                "ACME",
                                "Acme",
                                new BigDecimal("5000.00"),
                                2),
                        new ReportTotals.IncomePayerMonthRow(
                                YearMonth.of(2026, 10), null, null, new BigDecimal("50.00"), 1),
                        new ReportTotals.IncomePayerMonthRow(
                                YearMonth.of(2026, 11),
                                "CLAWBACK",
                                "Clawback",
                                new BigDecimal("-300.00"),
                                1));

        IncomeReport report = IncomeReport.fromMonths(range, cats, payers);
        CashFlow cf = ReportMath.cashFlow(cats, Map.of(), Map.of());

        assertThat(report.total()).isEqualByComparingTo(cf.income());
        assertThat(report.total()).isEqualByComparingTo("4750.00");
        assertThat(
                        sum(
                                report.byCategory().stream()
                                        .map(IncomeReport.CategoryLine::amount)
                                        .toList()))
                .isEqualByComparingTo(report.total());
        assertThat(sum(report.byPayer().stream().map(IncomeReport.PayerLine::amount).toList()))
                .isEqualByComparingTo(report.total());
        assertThat(
                        sum(
                                report.buckets().stream()
                                        .filter(b -> b.total() != null)
                                        .map(IncomeReport.Bucket::total)
                                        .toList()))
                .isEqualByComparingTo(report.total());
        for (IncomeReport.Bucket b : report.buckets()) {
            assertThat(sum(b.byCategory().values())).isEqualByComparingTo(b.total());
            assertThat(sum(b.byPayer().values())).isEqualByComparingTo(b.total());
        }
        assertThat(report.byCategory())
                .extracting(IncomeReport.CategoryLine::key)
                .containsExactly("income.paycheck", "income.interest", "income.other");
        assertThat(report.byCategory().get(2).amount()).isEqualByComparingTo("-300.00");
        assertThat(report.byPayer())
                .extracting(IncomeReport.PayerLine::merchantKey)
                .containsExactly("ACME", null, "CLAWBACK");
        assertThat(report.byPayer().get(1).merchant()).isNull();
        assertThat(report.byPayer().get(2).amount()).isEqualByComparingTo("-300.00");
    }

    @Test
    void noPayerSortsLastOnAmountTies() {
        ReportRange range =
                new ReportRange(
                        "this_month", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10));
        var rows =
                List.of(
                        new ReportTotals.IncomeDayRow(
                                LocalDate.of(2026, 12, 1),
                                "income.other",
                                null,
                                null,
                                new BigDecimal("100.00"),
                                1),
                        new ReportTotals.IncomeDayRow(
                                LocalDate.of(2026, 12, 1),
                                "income.other",
                                "ZEBRA",
                                "Zebra",
                                new BigDecimal("100.00"),
                                1));

        IncomeReport report = IncomeReport.fromDays(range, rows);

        assertThat(report.byPayer())
                .extracting(IncomeReport.PayerLine::merchantKey)
                .containsExactly("ZEBRA", null);
    }

    @Test
    void emptyRangeHasZeroTotalAndEmptyLines() {
        ReportRange range =
                new ReportRange(
                        "custom:2026-01-01..2026-01-31",
                        LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 1, 31));
        IncomeReport report = IncomeReport.fromDays(range, List.of());
        assertThat(report.total()).isEqualByComparingTo("0.00");
        assertThat(report.byCategory()).isEmpty();
        assertThat(report.byPayer()).isEmpty();
        assertThat(report.buckets()).hasSize(31);
        assertThat(report.buckets().get(0).total()).isEqualByComparingTo("0.00");
        assertThat(report.buckets().get(0).byCategory()).isEmpty();
        assertThat(report.buckets().get(0).byPayer()).isEmpty();
    }
}
