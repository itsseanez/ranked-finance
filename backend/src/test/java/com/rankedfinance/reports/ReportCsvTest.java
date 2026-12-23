package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.reports.ReportResponse.CashFlowItem;
import com.rankedfinance.reports.ReportResponse.CashFlowView;
import com.rankedfinance.reports.ReportResponse.MerchantSpending;
import com.rankedfinance.reports.ReportResponse.NetWorthTypePoint;
import com.rankedfinance.reports.ReportResponse.NetWorthView;
import com.rankedfinance.reports.ReportResponse.SpendingLine;
import com.rankedfinance.reports.ReportResponse.SpendingView;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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
                        netWorth);

        String csv = ReportCsv.of(ReportCsv.NET_WORTH, report, NAMES);

        // A group with no accounts that day (property here) is 0.00, so every row has every column.
        assertThat(csv)
                .isEqualTo(
                        "\uFEFF"
                                + "date,cash,investments,credit_cards,loans,property,total\r\n"
                                + "2026-11-30,1000.00,5000.00,-300.00,-2000.00,0.00,3700.00\r\n");
    }
}
