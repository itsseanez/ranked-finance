package com.rankedfinance.reports;

import com.rankedfinance.accounts.AccountGroups;
import com.rankedfinance.reports.ReportResponse.CashFlowItem;
import com.rankedfinance.reports.ReportResponse.IncomeCategoryLine;
import com.rankedfinance.reports.ReportResponse.IncomePayerLine;
import com.rankedfinance.reports.ReportResponse.IncomeSpendingBucket;
import com.rankedfinance.reports.ReportResponse.MerchantSpending;
import com.rankedfinance.reports.ReportResponse.NetWorthTypePoint;
import com.rankedfinance.reports.ReportResponse.SpendingLine;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One report section as CSV (RFC 4180: CRLF line ends, quotes around cells with a comma, quote or
 * line break), starting with a UTF-8 byte order mark so spreadsheet apps read accented names right.
 * Amounts are plain decimals, never formatted. Every key column has a readable name column beside
 * it. A text cell that a spreadsheet would run as a formula gets a leading {@code '}. Pure: it
 * formats a {@link ReportResponse} with the category names it is given.
 */
public final class ReportCsv {

    static final String CASH_FLOW = "cash-flow";
    static final String SPENDING = "spending";
    static final String INCOME = "income";
    static final String INCOME_SPENDING = "income-spending";
    static final String NET_WORTH = "net-worth";
    static final Set<String> SECTIONS =
            Set.of(CASH_FLOW, SPENDING, INCOME, INCOME_SPENDING, NET_WORTH);

    static final String BOM = "\uFEFF";

    static final List<String> CASH_FLOW_HEADER = List.of("side", "key", "name", "amount");
    static final List<String> SPENDING_HEADER =
            List.of(
                    "group",
                    "group_name",
                    "category",
                    "category_name",
                    "merchant",
                    "amount",
                    "previous",
                    "monthly_average");
    static final List<String> INCOME_HEADER =
            List.of("grouping", "key", "name", "amount", "transactions");

    static final List<String> TAG_HEADER =
            List.of("table", "key", "name", "spending", "income", "net", "transactions");

    /** Names of the cash-flow lines that aren't categories (ReportMath's flow keys). */
    static final Map<String, String> FLOW_NAMES =
            Map.of(
                    ReportMath.NET_REFUNDS, "Refunds beyond purchases",
                    ReportMath.FROM_SAVINGS, "From savings",
                    ReportMath.INCOME_REVERSED, "Income reversed",
                    ReportMath.INVESTED, "Invested",
                    ReportMath.KEPT_IN_CASH, "Kept in cash");

    // One column per panel group, in the panel's order (AccountGroups is the one list).
    // Stream.of(...).flatMap(List::stream) joins the lists, like [...a, ...b, ...c] in JavaScript.
    static final List<String> NET_WORTH_HEADER =
            Stream.of(List.of("date"), AccountGroups.KEYS, List.of("total"))
                    .flatMap(List::stream)
                    .toList();

    private static final Pattern NUMBER = Pattern.compile("[+-]?\\d+(\\.\\d+)?");

    private ReportCsv() {}

    /**
     * The section's CSV, header row first. {@code section} must be one of {@link #SECTIONS}; {@code
     * categoryNames} maps category and group keys to their names (an unknown key names itself).
     */
    static String of(String section, ReportResponse report, Map<String, String> categoryNames) {
        StringBuilder out = new StringBuilder(BOM);
        switch (section) {
            case CASH_FLOW -> {
                out.append(row(CASH_FLOW_HEADER));
                for (CashFlowItem f : report.cashFlow().sources()) {
                    out.append(row("source", f.key(), name(f.key(), categoryNames), f.amount()));
                }
                for (CashFlowItem f : report.cashFlow().uses()) {
                    out.append(row("use", f.key(), name(f.key(), categoryNames), f.amount()));
                }
            }
            case SPENDING -> {
                out.append(row(SPENDING_HEADER));
                for (SpendingLine g : report.spending().groups()) {
                    String groupName = name(g.key(), categoryNames);
                    out.append(
                            row(
                                    g.key(),
                                    groupName,
                                    "",
                                    "",
                                    "",
                                    g.amount(),
                                    g.previous(),
                                    g.monthlyAverage()));
                    for (SpendingLine c : g.categories()) {
                        out.append(
                                row(
                                        g.key(),
                                        groupName,
                                        c.key(),
                                        name(c.key(), categoryNames),
                                        "",
                                        c.amount(),
                                        c.previous(),
                                        c.monthlyAverage()));
                    }
                }
                for (MerchantSpending m : report.spending().topMerchants()) {
                    out.append(row("", "", "", "", m.merchant(), m.spending(), "", ""));
                }
            }
            case INCOME -> {
                out.append(row(INCOME_HEADER));
                for (IncomeCategoryLine c : report.income().byCategory()) {
                    out.append(
                            row("category", c.key(), name(c.key(), categoryNames), c.amount(), ""));
                }
                for (IncomePayerLine p : report.income().byPayer()) {
                    out.append(
                            row(
                                    "payer",
                                    p.merchantKey(),
                                    payerName(p),
                                    p.amount(),
                                    String.valueOf(p.count())));
                }
            }
            case INCOME_SPENDING -> {
                String unit = report.incomeSpending().unit();
                out.append(row(incomeSpendingHeader(unit)));
                for (IncomeSpendingBucket b : report.incomeSpending().buckets()) {
                    // Buckets after today have no amounts yet.
                    if (b.income() != null) {
                        out.append(row(incomeSpendingRow(unit, b)));
                    }
                }
            }
            case NET_WORTH -> {
                out.append(row(NET_WORTH_HEADER));
                for (NetWorthTypePoint p : report.netWorth().points()) {
                    List<String> cells = new ArrayList<>();
                    cells.add(p.date().toString());
                    for (String group : AccountGroups.KEYS) {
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

    /**
     * The tag page as one table: {@code table} says what a row is (a month, a spending group or
     * category, a merchant, an income category, or a payer), so each can be filtered on its own.
     */
    static String ofTag(TagReportResponse report, Map<String, String> categoryNames) {
        StringBuilder out = new StringBuilder(BOM).append(row(TAG_HEADER));
        for (TagReportResponse.TagMonth m : report.monthlyTrend()) {
            out.append(row("month", m.month(), m.month(), m.spending(), m.income(), m.net(), ""));
        }
        if (report.spending() != null) {
            for (SpendingLine g : report.spending().groups()) {
                out.append(tagSpending("spending_group", g, categoryNames));
                for (SpendingLine c : g.categories()) {
                    out.append(tagSpending("spending_category", c, categoryNames));
                }
            }
            for (MerchantSpending m : report.spending().topMerchants()) {
                out.append(
                        row(
                                "merchant",
                                m.merchantKey(),
                                m.merchant(),
                                m.spending(),
                                "",
                                "",
                                String.valueOf(m.count())));
            }
        }
        if (report.income() != null) {
            for (IncomeCategoryLine c : report.income().byCategory()) {
                out.append(
                        row(
                                "income_category",
                                c.key(),
                                name(c.key(), categoryNames),
                                "",
                                c.amount(),
                                "",
                                ""));
            }
            for (IncomePayerLine p : report.income().byPayer()) {
                out.append(
                        row(
                                "payer",
                                p.merchantKey(),
                                payerName(p),
                                "",
                                p.amount(),
                                "",
                                String.valueOf(p.count())));
            }
        }
        return out.toString();
    }

    private static String tagSpending(
            String table, SpendingLine line, Map<String, String> categoryNames) {
        return row(table, line.key(), name(line.key(), categoryNames), line.amount(), "", "", "");
    }

    private static String payerName(IncomePayerLine p) {
        if (p.merchantKey() == null) {
            return "No payer";
        }
        return p.merchant() != null && !p.merchant().isBlank() ? p.merchant() : p.merchantKey();
    }

    private static List<String> incomeSpendingHeader(String unit) {
        return switch (unit) {
            case "day" -> List.of("day", "income", "spending", "saved", "saved_so_far");
            case "week" ->
                    List.of(
                            "week_start",
                            "week_end",
                            "income",
                            "spending",
                            "saved",
                            "saved_so_far");
            default -> List.of(unit, "income", "spending", "saved", "savings_rate");
        };
    }

    private static List<String> incomeSpendingRow(String unit, IncomeSpendingBucket b) {
        String start = b.start().toString();
        String rate = b.savingsRate() == null ? "" : b.savingsRate().toString();
        return switch (unit) {
            case "day" -> List.of(start, b.income(), b.spending(), b.saved(), b.savedSoFar());
            case "week" ->
                    List.of(
                            start,
                            b.end().toString(),
                            b.income(),
                            b.spending(),
                            b.saved(),
                            b.savedSoFar());
            // The first 7 characters of a date are its month, the first 4 its year.
            case "month" ->
                    List.of(start.substring(0, 7), b.income(), b.spending(), b.saved(), rate);
            default -> List.of(start.substring(0, 4), b.income(), b.spending(), b.saved(), rate);
        };
    }

    private static String name(String key, Map<String, String> categoryNames) {
        String flow = FLOW_NAMES.get(key);
        if (flow != null) {
            return flow;
        }
        return categoryNames.getOrDefault(key, key);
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
