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
        NetWorthView netWorth,
        IncomeView income) {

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
     * One position of the running-total chart. {@code date} and {@code previousDate} are {@code
     * YYYY-MM-DD} for a daily chart and {@code YYYY-MM} for a monthly one; {@code date} names the
     * current period's day or month even after today (null past the period's end), {@code
     * previousDate} the previous period's (null past its end). {@code current} is null after today
     * or past the period's end; {@code previous} past the previous period's end or when there is no
     * previous line.
     */
    public record SpendingPacePoint(
            int position, String date, String previousDate, String current, String previous) {}

    /**
     * Spending's running total through the period against the previous period's, for the chart and
     * the line above it. {@code period} is {@code month}, {@code quarter}, {@code year}, {@code
     * last_12_months} or {@code custom}; {@code granularity} is {@code day} or {@code month}. The
     * previous period is the whole previous calendar period of the same kind (custom: the same
     * number of days just before, {@code previousDays}). {@code through} is the last counted day or
     * month and {@code currentToDate} the running total then; {@code previousAtSamePoint} is the
     * previous running total at the same position (its whole total when it is shorter, and always
     * for a custom range, whose two windows have the same number of days; for a running year, last
     * year's whole months before this one plus its same month up to the same day), and {@code
     * difference} is current minus previous. Both are null, and every point's {@code previous} too,
     * when no transaction is that old.
     */
    public record SpendingPaceView(
            String period,
            String granularity,
            List<SpendingPacePoint> points,
            String through,
            String currentToDate,
            String previousAtSamePoint,
            String difference,
            LocalDate previousFrom,
            LocalDate previousTo,
            long previousDays) {

        static SpendingPaceView of(SpendingPace.Pace p) {
            return new SpendingPaceView(
                    p.period() == SpendingPace.Period.TWELVE_MONTHS
                            ? "last_12_months"
                            : p.period().name().toLowerCase(java.util.Locale.ROOT),
                    p.granularity().name().toLowerCase(java.util.Locale.ROOT),
                    p.points().stream()
                            .map(
                                    x ->
                                            new SpendingPacePoint(
                                                    x.position(),
                                                    x.date(),
                                                    x.previousDate(),
                                                    money(x.current()),
                                                    money(x.previous())))
                            .toList(),
                    p.through(),
                    money(p.currentToDate()),
                    money(p.previousAtSamePoint()),
                    money(p.difference()),
                    p.previousRange().from(),
                    p.previousRange().to(),
                    p.previousDays());
        }
    }

    /**
     * {@code monthlyAverage} is over {@code averageMonths} complete months, null with fewer than 2.
     * {@code months} is no longer drawn (the running total in {@code pace} replaced it) but stays
     * for v1 compatibility.
     */
    public record SpendingView(
            List<SpendingLine> groups,
            List<SpendingMonth> months,
            String total,
            String previousTotal,
            String monthlyAverage,
            int averageMonths,
            List<MerchantSpending> topMerchants,
            SpendingPaceView pace) {

        static SpendingView of(
                SpendingReport s,
                int averageMonths,
                List<MerchantTotal> topMerchants,
                SpendingPace.Pace pace) {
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
                            .toList(),
                    SpendingPaceView.of(pace));
        }
    }

    /** {@code month} is {@code YYYY-MM}; {@code savingsRate} is null when income is 0 or less. */
    public record IncomeSpendingMonth(
            String month, String income, String spending, String saved, Integer savingsRate) {}

    /**
     * One day, week, month, or year, both ends included. {@code savedSoFar} is income minus
     * spending added up from the range's start. Amounts are null when the bucket starts after
     * today; {@code savingsRate} is null for days and weeks, and with no income.
     */
    public record IncomeSpendingBucket(
            LocalDate start,
            LocalDate end,
            String income,
            String spending,
            String saved,
            String savedSoFar,
            Integer savingsRate) {}

    /**
     * {@code months} has a row per month whatever the range. {@code buckets} split the range by
     * {@code unit}: {@code day}, {@code week} (from Monday), {@code month}, or {@code year}; the
     * first and last are cut at the period's edges.
     */
    public record IncomeSpendingView(
            List<IncomeSpendingMonth> months,
            boolean noIncome,
            String unit,
            List<IncomeSpendingBucket> buckets) {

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
                    i.noIncome(),
                    i.unit().name().toLowerCase(java.util.Locale.ROOT),
                    i.buckets().stream()
                            .map(
                                    b ->
                                            new IncomeSpendingBucket(
                                                    b.start(),
                                                    b.end(),
                                                    money(b.income()),
                                                    money(b.spending()),
                                                    money(b.saved()),
                                                    money(b.savedSoFar()),
                                                    b.savingsRate()))
                            .toList());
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

    /** One income category's net total. */
    public record IncomeCategoryLine(String key, String amount) {}

    /**
     * One payer's net income total. {@code merchantKey} and {@code merchant} are null for the "No
     * payer" line (income with no merchant).
     */
    public record IncomePayerLine(String merchantKey, String merchant, String amount, int count) {}

    /**
     * One day, week, month, or year of income split by category and by payer (map key {@code ""}
     * holds no-payer income). All three nullable fields are null for buckets starting after today.
     */
    public record IncomeBucket(
            LocalDate start,
            LocalDate end,
            Map<String, String> byCategory,
            Map<String, String> byPayer,
            String total) {}

    /** Net income breakdown for the Income tab, matching {@link CashFlowView#income()}. */
    public record IncomeView(
            String total,
            String unit,
            List<IncomeCategoryLine> byCategory,
            List<IncomePayerLine> byPayer,
            List<IncomeBucket> buckets) {

        static IncomeView of(IncomeReport i) {
            return new IncomeView(
                    money(i.total()),
                    i.unit().name().toLowerCase(java.util.Locale.ROOT),
                    i.byCategory().stream()
                            .map(c -> new IncomeCategoryLine(c.key(), money(c.amount())))
                            .toList(),
                    i.byPayer().stream()
                            .map(
                                    p ->
                                            new IncomePayerLine(
                                                    p.merchantKey(),
                                                    p.merchant(),
                                                    money(p.amount()),
                                                    p.count()))
                            .toList(),
                    i.buckets().stream()
                            .map(
                                    b ->
                                            new IncomeBucket(
                                                    b.start(),
                                                    b.end(),
                                                    moneyMapOrNull(b.byCategory()),
                                                    moneyMapOrNull(b.byPayer()),
                                                    money(b.total())))
                            .toList());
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

    private static Map<String, String> moneyMapOrNull(Map<String, BigDecimal> values) {
        return values == null ? null : moneyMap(values);
    }

    private static String month(YearMonth month) {
        return month.toString();
    }
}
