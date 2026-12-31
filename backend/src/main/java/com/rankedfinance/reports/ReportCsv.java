package com.rankedfinance.reports;

import com.rankedfinance.accounts.AccountGroups;
import com.rankedfinance.categories.Category;
import com.rankedfinance.categories.TransactionRow;
import com.rankedfinance.reports.ReportResponse.CashFlowItem;
import com.rankedfinance.reports.ReportResponse.IncomeCategoryLine;
import com.rankedfinance.reports.ReportResponse.IncomePayerLine;
import com.rankedfinance.reports.ReportResponse.IncomeSpendingBucket;
import com.rankedfinance.reports.ReportResponse.MerchantSpending;
import com.rankedfinance.reports.ReportResponse.NetWorthTypePoint;
import com.rankedfinance.reports.ReportResponse.SpendingLine;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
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

    /**
     * {@code section} says what a row is. {@code amount} is the period's figure (for net worth, its
     * end), {@code previous} last month's (its start), {@code change} the difference; {@code
     * percent_change} is against the monthly average. A savings rate is a whole percent.
     */
    static final List<String> MONTHLY_RECAP_HEADER =
            List.of(
                    "section",
                    "key",
                    "name",
                    "category",
                    "date",
                    "amount",
                    "previous",
                    "change",
                    "monthly_average",
                    "change_from_average",
                    "percent_change",
                    "transactions");

    /**
     * The same columns against last year (for net worth and Legend, the period's end against its
     * start); a {@code month} row fills the last ones.
     */
    static final List<String> YEARLY_RECAP_HEADER =
            List.of(
                    "section",
                    "key",
                    "name",
                    "date",
                    "amount",
                    "previous",
                    "change",
                    "percent_change",
                    "share",
                    "transactions",
                    "income",
                    "spending",
                    "saved",
                    "savings_rate",
                    "note");

    private static final Map<String, String> ACCOUNT_GROUP_NAMES =
            Map.of(
                    "cash", "Cash",
                    "investments", "Investments",
                    "credit_cards", "Credit cards",
                    "loans", "Loans",
                    "property", "Property");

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

    /** A monthly recap as one table, in the page's order. */
    static String ofMonthlyRecap(MonthlyRecapResponse recap, Map<String, String> categoryNames) {
        StringBuilder out = new StringBuilder(BOM).append(row(MONTHLY_RECAP_HEADER));
        for (List<String> r : rankRows(recap.rank(), recap.to())) {
            out.append(row(r.get(0), r.get(1), r.get(2), "", r.get(3), "", "", "", "", "", "", ""));
        }
        RecapViews.RecapSummaryView s = recap.summary();
        RecapViews.RecapPreviousView p = s.previous();
        RecapViews.RecapAverageView a = s.average();
        String[][] figures = {
            {
                "income",
                "Income",
                s.income(),
                p == null ? "" : p.income(),
                p == null ? "" : p.incomeChange(),
                a == null ? "" : a.income(),
                a == null ? "" : a.incomeChange()
            },
            {
                "spending",
                "Spending",
                s.spending(),
                p == null ? "" : p.spending(),
                p == null ? "" : p.spendingChange(),
                a == null ? "" : a.spending(),
                a == null ? "" : a.spendingChange()
            },
            {
                "saved",
                "Saved",
                s.saved(),
                p == null ? "" : p.saved(),
                p == null ? "" : p.savedChange(),
                a == null ? "" : a.saved(),
                a == null ? "" : a.savedChange()
            },
            {"invested", "Invested", s.invested(), "", "", "", ""},
            {
                "savings_rate",
                "Savings rate",
                text(s.savingsRate()),
                p == null ? "" : text(p.savingsRate()),
                p == null ? "" : text(p.savingsRateChange()),
                a == null ? "" : text(a.savingsRate()),
                a == null ? "" : text(a.savingsRateChange())
            }
        };
        for (String[] f : figures) {
            out.append(row("summary", f[0], f[1], "", "", f[2], f[3], f[4], f[5], f[6], "", ""));
        }
        for (List<String> r : netWorthRows(recap.netWorth())) {
            out.append(
                    row(
                            "net_worth",
                            r.get(0),
                            r.get(1),
                            "",
                            r.get(2),
                            r.get(3),
                            r.get(4),
                            r.get(5),
                            "",
                            "",
                            "",
                            ""));
        }
        for (MonthlyRecapResponse.RecapCategoryLine c : recap.topCategories()) {
            out.append(
                    row(
                            "top_category",
                            c.key(),
                            name(c.key(), categoryNames),
                            name(c.groupKey(), categoryNames),
                            "",
                            c.amount(),
                            c.previous(),
                            "",
                            c.monthlyAverage(),
                            c.changeFromAverage(),
                            "",
                            ""));
        }
        for (MonthlyRecapResponse.RecapCategoryChange c : recap.biggestChanges()) {
            out.append(
                    row(
                            "biggest_change",
                            c.key(),
                            name(c.key(), categoryNames),
                            name(c.groupKey(), categoryNames),
                            "",
                            c.amount(),
                            "",
                            "",
                            c.monthlyAverage(),
                            c.change(),
                            text(c.percentChange()),
                            ""));
        }
        for (TransactionRow t : recap.largestTransactions()) {
            // A row that was never categorized counts as Uncategorized, as in the totals.
            String category =
                    t.categoryKey() == null ? Category.UNCATEGORIZED_KEY : t.categoryKey();
            out.append(
                    row(
                            "largest_transaction",
                            category,
                            t.merchant() == null || t.merchant().isBlank()
                                    ? t.description()
                                    : t.merchant(),
                            name(category, categoryNames),
                            t.date().toString(),
                            t.amount(),
                            "",
                            "",
                            "",
                            "",
                            "",
                            ""));
        }
        for (RecapViews.RecapTag t : recap.tags()) {
            out.append(
                    row(
                            "tag",
                            t.id().toString(),
                            t.name(),
                            "",
                            "",
                            t.spending(),
                            "",
                            "",
                            "",
                            "",
                            "",
                            String.valueOf(t.count())));
        }
        return out.toString();
    }

    /** A yearly recap as one table, in the page's order. */
    static String ofYearlyRecap(YearlyRecapResponse recap, Map<String, String> categoryNames) {
        StringBuilder out = new StringBuilder(BOM).append(row(YEARLY_RECAP_HEADER));
        out.append(
                yearly(
                        "rank_at_start",
                        recap.rankAtStart(),
                        rankName(recap.rankAtStart()),
                        recap.from().toString()));
        for (List<String> r : rankRows(recap.rank(), recap.to())) {
            out.append(yearly(r.get(0), r.get(1), r.get(2), r.get(3)));
        }
        RecapViews.RecapSummaryView s = recap.summary();
        RecapViews.RecapPreviousView p = s.previous();
        out.append(
                yearly(
                        "summary",
                        "income",
                        "Income",
                        "",
                        s.income(),
                        p == null ? "" : p.income(),
                        p == null ? "" : p.incomeChange()));
        out.append(
                yearly(
                        "summary",
                        "spending",
                        "Spending",
                        "",
                        s.spending(),
                        p == null ? "" : p.spending(),
                        p == null ? "" : p.spendingChange()));
        out.append(
                yearly(
                        "summary",
                        "saved",
                        "Saved",
                        "",
                        s.saved(),
                        p == null ? "" : p.saved(),
                        p == null ? "" : p.savedChange()));
        out.append(yearly("summary", "invested", "Invested", "", s.invested()));
        out.append(
                yearly(
                        "summary",
                        "savings_rate",
                        "Savings rate",
                        "",
                        text(s.savingsRate()),
                        p == null ? "" : text(p.savingsRate()),
                        p == null ? "" : text(p.savingsRateChange())));
        for (List<String> r : netWorthRows(recap.netWorth())) {
            out.append(
                    yearly(
                            "net_worth",
                            r.get(0),
                            r.get(1),
                            r.get(2),
                            r.get(3),
                            r.get(4),
                            r.get(5)));
        }
        YearlyRecapResponse.RecapLegendView legend = recap.legend();
        String end = legend.end().date().toString();
        out.append(
                yearly(
                        "legend",
                        "assets",
                        "Savings counted toward Legend",
                        end,
                        legend.end().assets(),
                        legend.start().assets()));
        out.append(
                yearly(
                        "legend",
                        "yearly_spending",
                        "Yearly spending",
                        end,
                        legend.end().yearlySpending(),
                        legend.start().yearlySpending()));
        out.append(
                yearly(
                        "legend",
                        "years_covered",
                        "Years of spending covered",
                        end,
                        legend.end().yearsCovered(),
                        legend.start().yearsCovered(),
                        legend.yearsChange()));
        out.append(
                yearly(
                        "legend",
                        "target_years",
                        "Years of spending for Legend",
                        "",
                        String.valueOf(legend.targetYears())));
        for (YearlyRecapResponse.RecapGroupLine g : recap.groups()) {
            out.append(
                    yearly(
                            "spending_group",
                            g.key(),
                            name(g.key(), categoryNames),
                            "",
                            g.amount(),
                            g.previous(),
                            g.change(),
                            text(g.percentChange()),
                            text(g.share())));
        }
        for (YearlyRecapResponse.RecapMonth m : recap.months()) {
            String note =
                    m.month().equals(recap.bestMonth())
                            ? "best"
                            : m.month().equals(recap.worstMonth())
                                    ? "worst"
                                    : m.complete() ? "" : "so far";
            out.append(
                    yearly(
                            "month",
                            m.month(),
                            m.month(),
                            "",
                            "",
                            "",
                            "",
                            "",
                            "",
                            "",
                            m.income(),
                            m.spending(),
                            m.saved(),
                            text(m.savingsRate()),
                            note));
        }
        for (RecapViews.RecapTag t : recap.tags()) {
            out.append(
                    yearly(
                            "tag",
                            t.id().toString(),
                            t.name(),
                            "",
                            t.spending(),
                            "",
                            "",
                            "",
                            "",
                            String.valueOf(t.count())));
        }
        return out.toString();
    }

    /** A yearly recap row: these cells, then empty ones up to the header's width. */
    private static String yearly(String... cells) {
        return row(Arrays.copyOf(cells, YEARLY_RECAP_HEADER.size()));
    }

    /** The rank held on {@code to} and each change: section, rank key, name, and date. */
    private static List<List<String>> rankRows(ReportRankLine.RankLineView rank, LocalDate to) {
        List<List<String>> rows = new ArrayList<>();
        rows.add(Arrays.asList("rank", rank.held(), rankName(rank.held()), to.toString()));
        for (ReportRankLine.RankChange c : rank.changes()) {
            rows.add(
                    Arrays.asList(
                            "rank_" + c.kind(), c.rank(), rankName(c.rank()), c.date().toString()));
        }
        return rows;
    }

    /** Each group and the total: key, name, end date, end, start, and change. */
    private static List<List<String>> netWorthRows(RecapViews.RecapNetWorthView n) {
        List<List<String>> rows = new ArrayList<>();
        if (n == null) {
            return rows;
        }
        String date = n.endDate().toString();
        for (RecapViews.RecapNetWorthGroup g : n.groups()) {
            rows.add(
                    List.of(
                            g.group(),
                            ACCOUNT_GROUP_NAMES.getOrDefault(g.group(), g.group()),
                            date,
                            g.end(),
                            g.start(),
                            g.change()));
        }
        rows.add(
                List.of("total", "Net worth", date, n.endTotal(), n.startTotal(), n.changeTotal()));
        return rows;
    }

    /** "Silver" for {@code silver}; a null key is below Iron. */
    private static String rankName(String key) {
        return key == null
                ? "No rank"
                : key.substring(0, 1).toUpperCase(Locale.ROOT) + key.substring(1);
    }

    private static String text(Integer value) {
        return value == null ? "" : value.toString();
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
