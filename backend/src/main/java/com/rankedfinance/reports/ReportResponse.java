package com.rankedfinance.reports;

import com.rankedfinance.reports.ReportRankLine.RankLineView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The whole Reports page for one range and filter. Money is a decimal string (ADR 0017); percents
 * are whole numbers. Net worth ignores the filter: it always covers every counted account. {@code
 * today} is the owner's date in their time zone, so the page knows which period is the current one
 * without reading the browser's clock.
 */
public record ReportResponse(
        String range,
        LocalDate from,
        LocalDate to,
        LocalDate today,
        String currency,
        RankLineView rank,
        CashFlowView cashFlow,
        SpendingView spending,
        IncomeSpendingView incomeSpending,
        NetWorthView netWorth) {

    public record CashFlowItem(String key, String amount) {}

    public record CashFlowView(
            List<CashFlowItem> sources,
            List<CashFlowItem> uses,
            String income,
            String spending,
            String invested,
            String saved,
            String keptInCash,
            String fromSavings,
            Integer savingsRate,
            boolean noIncome) {

        static CashFlowView of(CashFlow c) {
            return new CashFlowView(
                    items(c.sources()),
                    items(c.uses()),
                    money(c.income()),
                    money(c.spending()),
                    money(c.invested()),
                    money(c.saved()),
                    money(c.keptInCash()),
                    money(c.fromSavings()),
                    c.savingsRate(),
                    c.noIncome());
        }

        private static List<CashFlowItem> items(List<CashFlow.Flow> flows) {
            return flows.stream().map(f -> new CashFlowItem(f.key(), money(f.amount()))).toList();
        }
    }

    /** A spending group (with its categories) or a category (with none). */
    public record SpendingLine(
            String key,
            String amount,
            String previous,
            String monthlyAverage,
            List<SpendingLine> categories) {

        static SpendingLine of(SpendingReport.Line l) {
            return new SpendingLine(
                    l.key(),
                    money(l.amount()),
                    money(l.previous()),
                    money(l.monthlyAverage()),
                    l.categories().stream().map(SpendingLine::of).toList());
        }
    }

    /** {@code month} is {@code YYYY-MM}. */
    public record SpendingMonth(String month, Map<String, String> byGroup, String total) {}

    public record MerchantSpending(
            String merchantKey, String merchant, String spending, int count) {}

    /**
     * {@code monthlyAverage} is over {@code averageMonths} complete months, null with fewer than 2.
     */
    public record SpendingView(
            List<SpendingLine> groups,
            List<SpendingMonth> months,
            String total,
            String previousTotal,
            String monthlyAverage,
            int averageMonths,
            List<MerchantSpending> topMerchants) {

        static SpendingView of(
                SpendingReport s, int averageMonths, List<MerchantTotal> topMerchants) {
            return new SpendingView(
                    s.groups().stream().map(SpendingLine::of).toList(),
                    s.months().stream()
                            .map(
                                    m ->
                                            new SpendingMonth(
                                                    month(m.month()),
                                                    moneyMap(m.byGroup()),
                                                    money(m.total())))
                            .toList(),
                    money(s.total()),
                    money(s.previousTotal()),
                    money(s.monthlyAverage()),
                    averageMonths,
                    topMerchants.stream()
                            .map(
                                    t ->
                                            new MerchantSpending(
                                                    t.merchantKey(),
                                                    t.merchant(),
                                                    money(t.spending()),
                                                    t.count()))
                            .toList());
        }
    }

    /** {@code month} is {@code YYYY-MM}; {@code savingsRate} is null when income is 0 or less. */
    public record IncomeSpendingMonth(
            String month, String income, String spending, String saved, Integer savingsRate) {}

    public record IncomeSpendingView(List<IncomeSpendingMonth> months, boolean noIncome) {

        static IncomeSpendingView of(IncomeSpending i) {
            return new IncomeSpendingView(
                    i.months().stream()
                            .map(
                                    m ->
                                            new IncomeSpendingMonth(
                                                    month(m.month()),
                                                    money(m.income()),
                                                    money(m.spending()),
                                                    money(m.saved()),
                                                    m.savingsRate()))
                            .toList(),
                    i.noIncome());
        }
    }

    /** One day's value per panel group (credit cards and loans negative), and their sum. */
    public record NetWorthTypePoint(LocalDate date, Map<String, String> byGroup, String total) {}

    /**
     * {@code change} is last minus first per group; for credit cards and loans, positive means debt
     * fell.
     */
    public record NetWorthView(List<NetWorthTypePoint> points, Map<String, String> change) {

        static NetWorthView of(NetWorthByType.NetWorthView n) {
            return new NetWorthView(
                    n.points().stream()
                            .map(
                                    p ->
                                            new NetWorthTypePoint(
                                                    p.date(),
                                                    moneyMap(p.byGroup()),
                                                    money(p.total())))
                            .toList(),
                    moneyMap(n.change()));
        }
    }

    static String money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static Map<String, String> moneyMap(Map<String, BigDecimal> values) {
        Map<String, String> out = new TreeMap<>();
        values.forEach((k, v) -> out.put(k, money(v)));
        return out;
    }

    private static String month(YearMonth month) {
        return month.toString();
    }
}
