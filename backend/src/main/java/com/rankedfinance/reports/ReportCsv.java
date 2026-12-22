package com.rankedfinance.reports;

import com.rankedfinance.reports.ReportResponse.CashFlowItem;
import com.rankedfinance.reports.ReportResponse.IncomeSpendingMonth;
import com.rankedfinance.reports.ReportResponse.MerchantSpending;
import com.rankedfinance.reports.ReportResponse.NetWorthTypePoint;
import com.rankedfinance.reports.ReportResponse.SpendingLine;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One report section as CSV (RFC 4180: CRLF line ends, quotes around cells with a comma, quote or
 * line break). Amounts are plain decimals, never formatted. A text cell that a spreadsheet would
 * run as a formula gets a leading {@code '}. Pure: it formats a {@link ReportResponse}.
 */
public final class ReportCsv {

    static final String CASH_FLOW = "cash-flow";
    static final String SPENDING = "spending";
    static final String INCOME_SPENDING = "income-spending";
    static final String NET_WORTH = "net-worth";
    static final Set<String> SECTIONS = Set.of(CASH_FLOW, SPENDING, INCOME_SPENDING, NET_WORTH);

    static final List<String> CASH_FLOW_HEADER = List.of("side", "key", "amount");
    static final List<String> SPENDING_HEADER =
            List.of("group", "category", "merchant", "amount", "previous", "monthly_average");
    static final List<String> INCOME_SPENDING_HEADER =
            List.of("month", "income", "spending", "saved", "savings_rate");
    static final List<String> NET_WORTH_GROUPS =
            List.of("cash", "investments", "liabilities", "property");
    static final List<String> NET_WORTH_HEADER =
            List.of("date", "cash", "investments", "liabilities", "property", "total");

    private static final Pattern NUMBER = Pattern.compile("[+-]?\\d+(\\.\\d+)?");

    private ReportCsv() {}

    /** The section's CSV, header row first. {@code section} must be one of {@link #SECTIONS}. */
    static String of(String section, ReportResponse report) {
        StringBuilder out = new StringBuilder();
        switch (section) {
            case CASH_FLOW -> {
                out.append(row(CASH_FLOW_HEADER));
                for (CashFlowItem f : report.cashFlow().sources()) {
                    out.append(row("source", f.key(), f.amount()));
                }
                for (CashFlowItem f : report.cashFlow().uses()) {
                    out.append(row("use", f.key(), f.amount()));
                }
            }
            case SPENDING -> {
                out.append(row(SPENDING_HEADER));
                for (SpendingLine g : report.spending().groups()) {
                    out.append(row(g.key(), "", "", g.amount(), g.previous(), g.monthlyAverage()));
                    for (SpendingLine c : g.categories()) {
                        out.append(
                                row(
                                        g.key(),
                                        c.key(),
                                        "",
                                        c.amount(),
                                        c.previous(),
                                        c.monthlyAverage()));
                    }
                }
                for (MerchantSpending m : report.spending().topMerchants()) {
                    out.append(row("", "", m.merchant(), m.spending(), "", ""));
                }
            }
            case INCOME_SPENDING -> {
                out.append(row(INCOME_SPENDING_HEADER));
                for (IncomeSpendingMonth m : report.incomeSpending().months()) {
                    out.append(
                            row(
                                    m.month(),
                                    m.income(),
                                    m.spending(),
                                    m.saved(),
                                    m.savingsRate() == null ? "" : m.savingsRate().toString()));
                }
            }
            case NET_WORTH -> {
                out.append(row(NET_WORTH_HEADER));
                for (NetWorthTypePoint p : report.netWorth().points()) {
                    List<String> cells = new ArrayList<>();
                    cells.add(p.date().toString());
                    for (String group : NET_WORTH_GROUPS) {
                        cells.add(p.byGroup().getOrDefault(group, "0.00"));
                    }
                    cells.add(p.total());
                    out.append(row(cells));
                }
            }
            default -> throw new IllegalArgumentException("unknown section " + section);
        }
        return out.toString();
    }

    static String row(String... cells) {
        return row(Arrays.asList(cells));
    }

    /** One CSV line ending in CRLF, each cell escaped and quoted as needed. */
    static String row(List<String> cells) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                line.append(',');
            }
            line.append(quote(cell(cells.get(i))));
        }
        return line.append("\r\n").toString();
    }

    /**
     * The cell's text with a leading {@code '} when a spreadsheet would read it as a formula: it
     * starts with {@code =}, {@code +}, {@code -} or {@code @} (or a tab or carriage return) and
     * isn't a plain number. Null is empty.
     */
    static String cell(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        boolean risky =
                first == '='
                        || first == '+'
                        || first == '-'
                        || first == '@'
                        || first == '\t'
                        || first == '\r';
        if (risky && !NUMBER.matcher(value).matches()) {
            return "'" + value;
        }
        return value;
    }

    private static String quote(String cell) {
        if (cell.indexOf(',') < 0
                && cell.indexOf('"') < 0
                && cell.indexOf('\n') < 0
                && cell.indexOf('\r') < 0) {
            return cell;
        }
        return '"' + cell.replace("\"", "\"\"") + '"';
    }
}
