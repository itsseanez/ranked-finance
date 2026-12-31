package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.TransactionRow;
import com.rankedfinance.reports.ReportResponse.CashFlowItem;
import com.rankedfinance.reports.ReportResponse.CashFlowView;
import com.rankedfinance.reports.ReportResponse.IncomeCategoryLine;
import com.rankedfinance.reports.ReportResponse.IncomePayerLine;
import com.rankedfinance.reports.ReportResponse.IncomeSpendingBucket;
import com.rankedfinance.reports.ReportResponse.IncomeSpendingView;
import com.rankedfinance.reports.ReportResponse.IncomeView;
import com.rankedfinance.reports.ReportResponse.MerchantSpending;
import com.rankedfinance.reports.ReportResponse.NetWorthTypePoint;
import com.rankedfinance.reports.ReportResponse.NetWorthView;
import com.rankedfinance.reports.ReportResponse.SpendingLine;
import com.rankedfinance.reports.ReportResponse.SpendingView;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReportCsvTest {

    @Test
    void formulaCellsAreEscaped() {
        assertThat(ReportCsv.cell("=HYPERLINK(\"x\")")).isEqualTo("'=HYPERLINK(\"x\")");
        assertThat(ReportCsv.cell("+SUM(A1)")).isEqualTo("'+SUM(A1)");
        assertThat(ReportCsv.cell("-cmd")).isEqualTo("'-cmd");
        assertThat(ReportCsv.cell("@A1")).isEqualTo("'@A1");
        assertThat(ReportCsv.cell("-12.50")).isEqualTo("-12.50");
        assertThat(ReportCsv.cell("12.50")).isEqualTo("12.50");
        assertThat(ReportCsv.cell(null)).isEmpty();

        // Then RFC 4180 quoting: a cell with a quote, comma or line break is wrapped in quotes,
        // and its quotes are doubled.
        assertThat(ReportCsv.row(List.of("=HYPERLINK(\"x\")", "-12.50", "A, B", "two\nlines")))
                .isEqualTo("\"'=HYPERLINK(\"\"x\"\")\",-12.50,\"A, B\",\"two\nlines\"\r\n");
    }

    static final Map<String, String> NAMES =
            Map.of(
                    "income",
                    "Income",
                    "income.paycheck",
                    "Paycheck",
                    "food",
                    "Food & dining",
                    "food.groceries",
                    "Groceries");

    private static ReportResponse report(CashFlowView cashFlow, SpendingView spending) {
        return new ReportResponse(
                "custom",
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30),
                LocalDate.of(2026, 12, 13),
                "USD",
                null,
                cashFlow,
                spending,
                null,
                null,
                null);
    }

    @Test
    void cashFlowNamesEachKey() {
        CashFlowView cashFlow =
                new CashFlowView(
                        List.of(
                                new CashFlowItem("income.paycheck", "100.00"),
                                new CashFlowItem("net_refunds", "5.00"),
                                new CashFlowItem("from_savings", "1.00")),
                        List.of(
                                new CashFlowItem("food", "50.00"),
                                new CashFlowItem("income_reversed", "2.00"),
                                new CashFlowItem("invested", "30.00"),
                                new CashFlowItem("kept_in_cash", "24.00"),
                                new CashFlowItem("mystery.key", "0.00")),
                        "100.00",
                        "50.00",
                        "30.00",
                        "54.00",
                        "24.00",
                        "1.00",
                        54,
                        false);

        String csv = ReportCsv.of(ReportCsv.CASH_FLOW, report(cashFlow, null), NAMES);

        assertThat(csv)
                .isEqualTo(
                        "\uFEFF"
                                + "side,key,name,amount\r\n"
                                + "source,income.paycheck,Paycheck,100.00\r\n"
                                + "source,net_refunds,Refunds beyond purchases,5.00\r\n"
                                + "source,from_savings,From savings,1.00\r\n"
                                + "use,food,Food & dining,50.00\r\n"
                                + "use,income_reversed,Income reversed,2.00\r\n"
                                + "use,invested,Invested,30.00\r\n"
                                + "use,kept_in_cash,Kept in cash,24.00\r\n"
                                + "use,mystery.key,mystery.key,0.00\r\n");
    }

    @Test
    void spendingNamesGroupsAndCategories() {
        SpendingLine groceries =
                new SpendingLine("food.groceries", "40.00", "30.00", null, List.of());
        SpendingLine food = new SpendingLine("food", "40.00", "30.00", "35.00", List.of(groceries));
        SpendingView spending =
                new SpendingView(
                        List.of(food),
                        List.of(),
                        "40.00",
                        "30.00",
                        "35.00",
                        2,
                        List.of(new MerchantSpending("KROGER", "Kroger", "40.00", 2)),
                        null);

        String csv = ReportCsv.of(ReportCsv.SPENDING, report(null, spending), NAMES);

        assertThat(csv)
                .isEqualTo(
                        "\uFEFF"
                                + "group,group_name,category,category_name,merchant,amount,previous,"
                                + "monthly_average\r\n"
                                + "food,Food & dining,,,,40.00,30.00,35.00\r\n"
                                + "food,Food & dining,food.groceries,Groceries,,40.00,30.00,\r\n"
                                + ",,,,Kroger,40.00,,\r\n");
    }

    @Test
    void netWorthHasAColumnPerPanelGroupWithDebtsNegative() {
        NetWorthView netWorth =
                new NetWorthView(
                        List.of(
                                new NetWorthTypePoint(
                                        LocalDate.of(2026, 11, 30),
                                        Map.of(
                                                "cash", "1000.00",
                                                "investments", "5000.00",
                                                "credit_cards", "-300.00",
                                                "loans", "-2000.00"),
                                        "3700.00")),
                        Map.of());
        ReportResponse report =
                new ReportResponse(
                        "custom",
                        LocalDate.of(2026, 11, 1),
                        LocalDate.of(2026, 11, 30),
                        LocalDate.of(2026, 12, 13),
                        "USD",
                        null,
                        null,
                        null,
                        null,
                        netWorth,
                        null);

        String csv = ReportCsv.of(ReportCsv.NET_WORTH, report, NAMES);

        // A group with no accounts that day (property here) is 0.00, so every row has every column.
        assertThat(csv)
                .isEqualTo(
                        "\uFEFF"
                                + "date,cash,investments,credit_cards,loans,property,total\r\n"
                                + "2026-11-30,1000.00,5000.00,-300.00,-2000.00,0.00,3700.00\r\n");
    }

    private static IncomeSpendingBucket bucket(
            String start, String end, String savedSoFar, Integer rate) {
        boolean counted = savedSoFar != null;
        return new IncomeSpendingBucket(
                LocalDate.parse(start),
                LocalDate.parse(end),
                counted ? "100.00" : null,
                counted ? "40.00" : null,
                counted ? "60.00" : null,
                savedSoFar,
                rate);
    }

    private static String incomeSpendingCsv(String unit, IncomeSpendingBucket... buckets) {
        ReportResponse report =
                new ReportResponse(
                        "custom",
                        LocalDate.of(2026, 11, 1),
                        LocalDate.of(2026, 11, 30),
                        LocalDate.of(2026, 12, 13),
                        "USD",
                        null,
                        null,
                        null,
                        new IncomeSpendingView(List.of(), false, unit, List.of(buckets)),
                        null,
                        null);
        return ReportCsv.of(ReportCsv.INCOME_SPENDING, report, NAMES);
    }

    @Test
    void incomeSpendingFollowsTheUnit() {
        // A bucket after today has no amounts, so it is left out.
        assertThat(
                        incomeSpendingCsv(
                                "day",
                                bucket("2026-12-13", "2026-12-13", "160.00", null),
                                bucket("2026-12-14", "2026-12-14", null, null)))
                .isEqualTo(
                        "\uFEFF"
                                + "day,income,spending,saved,saved_so_far\r\n"
                                + "2026-12-13,100.00,40.00,60.00,160.00\r\n");
        assertThat(
                        incomeSpendingCsv(
                                "week",
                                bucket("2026-12-07", "2026-12-13", "160.00", null),
                                bucket("2026-12-14", "2026-12-20", null, null)))
                .isEqualTo(
                        "\uFEFF"
                                + "week_start,week_end,income,spending,saved,saved_so_far\r\n"
                                + "2026-12-07,2026-12-13,100.00,40.00,60.00,160.00\r\n");
        assertThat(
                        incomeSpendingCsv(
                                "month",
                                bucket("2026-03-10", "2026-03-31", "60.00", 60),
                                bucket("2026-04-01", "2026-04-30", "120.00", null)))
                .isEqualTo(
                        "\uFEFF"
                                + "month,income,spending,saved,savings_rate\r\n"
                                + "2026-03,100.00,40.00,60.00,60\r\n"
                                + "2026-04,100.00,40.00,60.00,\r\n");
        assertThat(incomeSpendingCsv("year", bucket("2022-06-15", "2022-12-31", "60.00", 60)))
                .isEqualTo(
                        "\uFEFF"
                                + "year,income,spending,saved,savings_rate\r\n"
                                + "2022,100.00,40.00,60.00,60\r\n");
    }

    @Test
    void incomeCsvIncludesCategoriesPayersNoPayerAndEscapesFormulas() {
        IncomeView income =
                new IncomeView(
                        "2900.00",
                        "month",
                        List.of(
                                new IncomeCategoryLine("income.paycheck", "3000.00"),
                                new IncomeCategoryLine("income.other", "-100.00")),
                        List.of(
                                new IncomePayerLine("ACME", "=HYPERLINK(\"bad\")", "3000.00", 2),
                                new IncomePayerLine(null, null, "50.00", 1),
                                new IncomePayerLine("CLAWBACK", "Clawback", "-150.00", 1)),
                        List.of());
        ReportResponse report =
                new ReportResponse(
                        "custom",
                        LocalDate.of(2026, 11, 1),
                        LocalDate.of(2026, 11, 30),
                        LocalDate.of(2026, 12, 13),
                        "USD",
                        null,
                        null,
                        null,
                        null,
                        null,
                        income);

        String csv = ReportCsv.of(ReportCsv.INCOME, report, NAMES);

        assertThat(csv)
                .isEqualTo(
                        "\uFEFF"
                                + "grouping,key,name,amount,transactions\r\n"
                                + "category,income.paycheck,Paycheck,3000.00,\r\n"
                                + "category,income.other,income.other,-100.00,\r\n"
                                + "payer,ACME,\"'=HYPERLINK(\"\"bad\"\")\",3000.00,2\r\n"
                                + "payer,,No payer,50.00,1\r\n"
                                + "payer,CLAWBACK,Clawback,-150.00,1\r\n");
    }

    private static final UUID TAG = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static final ReportRankLine.RankLineView SILVER =
            new ReportRankLine.RankLineView(
                    "silver",
                    List.of(
                            new ReportRankLine.RankChange(
                                    LocalDate.of(2026, 10, 9), "silver", "earned"),
                            new ReportRankLine.RankChange(
                                    LocalDate.of(2026, 10, 20), null, "dropped")));

    private static final RecapViews.RecapNetWorthView NET_WORTH =
            new RecapViews.RecapNetWorthView(
                    LocalDate.of(2026, 10, 1),
                    LocalDate.of(2026, 10, 31),
                    "-100.00",
                    "50.00",
                    "150.00",
                    List.of(
                            new RecapViews.RecapNetWorthGroup(
                                    "credit_cards", "-100.00", "-20.00", "80.00")));

    @Test
    void aMonthlyRecapIsOneTableWithNames() {
        TransactionRow purchase =
                new TransactionRow(
                        TAG,
                        TAG,
                        "Card",
                        LocalDate.of(2026, 10, 5),
                        "-40.00",
                        "USD",
                        "raw text",
                        "=cmd, Inc",
                        "CMD",
                        "food.groceries",
                        null,
                        false,
                        null,
                        null,
                        null);
        MonthlyRecapResponse recap =
                new MonthlyRecapResponse(
                        "2026-10",
                        LocalDate.of(2026, 10, 1),
                        LocalDate.of(2026, 10, 31),
                        LocalDate.of(2026, 11, 27),
                        "USD",
                        null,
                        null,
                        SILVER,
                        new RecapViews.RecapSummaryView(
                                "100.00",
                                "140.00",
                                "-40.00",
                                "0.00",
                                -40,
                                new RecapViews.RecapPreviousView(
                                        "90.00", "45.00", "45.00", 50, "10.00", "95.00", "-85.00",
                                        -90),
                                null),
                        NET_WORTH,
                        12,
                        List.of(
                                new MonthlyRecapResponse.RecapCategoryLine(
                                        "food.groceries", "food", "40.00", null, "30.00", "10.00")),
                        List.of(
                                new MonthlyRecapResponse.RecapCategoryChange(
                                        "food.groceries", "food", "40.00", "30.00", "10.00", 33)),
                        List.of(purchase),
                        List.of(new RecapViews.RecapTag(TAG, "+Trip", "sky", "40.00", 1)));

        assertThat(ReportCsv.ofMonthlyRecap(recap, NAMES).split("\r\n"))
                .containsExactly(
                        "\uFEFFsection,key,name,category,date,amount,previous,change,"
                                + "monthly_average,change_from_average,percent_change,transactions",
                        "rank,silver,Silver,,2026-10-31,,,,,,,",
                        "rank_earned,silver,Silver,,2026-10-09,,,,,,,",
                        "rank_dropped,,No rank,,2026-10-20,,,,,,,",
                        "summary,income,Income,,,100.00,90.00,10.00,,,,",
                        "summary,spending,Spending,,,140.00,45.00,95.00,,,,",
                        "summary,saved,Saved,,,-40.00,45.00,-85.00,,,,",
                        "summary,invested,Invested,,,0.00,,,,,,",
                        "summary,savings_rate,Savings rate,,,-40,50,-90,,,,",
                        "net_worth,credit_cards,Credit cards,,2026-10-31,-20.00,-100.00,80.00,,,,",
                        "net_worth,total,Net worth,,2026-10-31,50.00,-100.00,150.00,,,,",
                        "top_category,food.groceries,Groceries,Food & dining,,40.00,,,30.00,"
                                + "10.00,,",
                        "biggest_change,food.groceries,Groceries,Food & dining,,40.00,,,30.00,"
                                + "10.00,33,",
                        "largest_transaction,food.groceries,\"'=cmd, Inc\",Groceries,2026-10-05,"
                                + "-40.00,,,,,,",
                        "tag," + TAG + ",'+Trip,,,40.00,,,,,,1");
    }

    @Test
    void aYearlyRecapIsOneTableWithNames() {
        LocalDate end = LocalDate.of(2026, 11, 27);
        YearlyRecapResponse recap =
                new YearlyRecapResponse(
                        2026,
                        true,
                        LocalDate.of(2026, 1, 1),
                        end,
                        end,
                        "USD",
                        null,
                        null,
                        null,
                        null,
                        null,
                        new ReportRankLine.RankLineView("iron", List.of()),
                        new RecapViews.RecapSummaryView(
                                "0.00", "40.00", "-40.00", "0.00", null, null, null),
                        null,
                        new YearlyRecapResponse.RecapLegendView(
                                new YearlyRecapResponse.RecapLegendPoint(
                                        LocalDate.of(2026, 1, 1), null, null, null),
                                new YearlyRecapResponse.RecapLegendPoint(
                                        end, "500.00", "1000.00", "0.5"),
                                null,
                                25),
                        List.of(
                                new YearlyRecapResponse.RecapGroupLine(
                                        "food", "40.00", null, null, null, 100)),
                        List.of(
                                new YearlyRecapResponse.RecapMonth(
                                        "2026-10", "10.00", "5.00", "5.00", 50, true, true),
                                new YearlyRecapResponse.RecapMonth(
                                        "2026-11", "0.00", "35.00", "-35.00", null, false, false)),
                        "2026-10",
                        null,
                        List.of(new RecapViews.RecapTag(TAG, "Trip", "sky", "40.00", 2)));

        assertThat(ReportCsv.ofYearlyRecap(recap, NAMES).split("\r\n"))
                .containsExactly(
                        "\uFEFFsection,key,name,date,amount,previous,change,percent_change,share,"
                                + "transactions,income,spending,saved,savings_rate,note",
                        "rank_at_start,,No rank,2026-01-01,,,,,,,,,,,",
                        "rank,iron,Iron,2026-11-27,,,,,,,,,,,",
                        "summary,income,Income,,0.00,,,,,,,,,,",
                        "summary,spending,Spending,,40.00,,,,,,,,,,",
                        "summary,saved,Saved,,-40.00,,,,,,,,,,",
                        "summary,invested,Invested,,0.00,,,,,,,,,,",
                        "summary,savings_rate,Savings rate,,,,,,,,,,,,",
                        "legend,assets,Savings counted toward Legend,2026-11-27,500.00,,,,,,,,,,",
                        "legend,yearly_spending,Yearly spending,2026-11-27,1000.00,,,,,,,,,,",
                        "legend,years_covered,Years of spending covered,2026-11-27,0.5,,,,,,,,,,",
                        "legend,target_years,Years of spending for Legend,,25,,,,,,,,,,",
                        "spending_group,food,Food & dining,,40.00,,,,100,,,,,,",
                        "month,2026-10,2026-10,,,,,,,,10.00,5.00,5.00,50,best",
                        "month,2026-11,2026-11,,,,,,,,0.00,35.00,-35.00,,so far",
                        "tag," + TAG + ",Trip,,40.00,,,,,2,,,,,");
    }
}
