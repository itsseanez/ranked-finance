package com.rankedfinance.reports;

import com.rankedfinance.categories.CategoryKind;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

/**
 * The Income tab's numbers: net income total, breakdown by category and by payer, and period
 * buckets matching {@link IncomeSpendingBuckets}. Pure: no database, no clock. Sums stay exact and
 * round to cents (HALF_UP) only on the way out.
 */
public record IncomeReport(
        BigDecimal total,
        IncomeSpendingBuckets.Unit unit,
        List<CategoryLine> byCategory,
        List<PayerLine> byPayer,
        List<Bucket> buckets) {

    /** Map key for income with no merchant inside {@link Bucket#byPayer()}. */
    static final String NO_PAYER_KEY = "";

    public record CategoryLine(String key, BigDecimal amount) {}

    public record PayerLine(String merchantKey, String merchant, BigDecimal amount, int count) {}

    public record Bucket(
            LocalDate start,
            LocalDate end,
            Map<String, BigDecimal> byCategory,
            Map<String, BigDecimal> byPayer,
            BigDecimal total) {}

    private record Entry(
            LocalDate date,
            String categoryKey,
            String payerKey,
            String merchant,
            BigDecimal amount,
            int count) {}

    /**
     * Day or week buckets, ending at the calendar period end so future slots remain on the axis
     * with null amounts.
     */
    static IncomeReport fromDays(ReportRange range, List<ReportTotals.IncomeDayRow> rows) {
        IncomeSpendingBuckets.Unit unit = IncomeSpendingBuckets.unitOf(range);
        UnaryOperator<LocalDate> endOf =
                unit == IncomeSpendingBuckets.Unit.DAY
                        ? start -> start
                        : start -> start.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        List<Entry> categoryEntries = new ArrayList<>(rows.size());
        List<Entry> payerEntries = new ArrayList<>(rows.size());
        for (ReportTotals.IncomeDayRow r : rows) {
            categoryEntries.add(
                    new Entry(r.date(), r.categoryKey(), null, null, r.amount(), r.count()));
            String payerKey = r.merchantKey() == null ? NO_PAYER_KEY : r.merchantKey();
            payerEntries.add(
                    new Entry(r.date(), null, payerKey, r.merchant(), r.amount(), r.count()));
        }
        return build(
                range,
                SpendingPace.fullPeriod(range).to(),
                unit,
                endOf,
                categoryEntries,
                payerEntries);
    }

    /** Month or year buckets, cut at the range edges. */
    static IncomeReport fromMonths(
            ReportRange range,
            List<MonthCategoryTotal> monthCategories,
            List<ReportTotals.IncomePayerMonthRow> payerMonths) {
        IncomeSpendingBuckets.Unit unit = IncomeSpendingBuckets.unitOf(range);
        UnaryOperator<LocalDate> endOf =
                unit == IncomeSpendingBuckets.Unit.YEAR
                        ? start -> start.with(TemporalAdjusters.lastDayOfYear())
                        : start -> start.with(TemporalAdjusters.lastDayOfMonth());
        List<Entry> categoryEntries = new ArrayList<>();
        for (MonthCategoryTotal t : monthCategories) {
            if (t.kind() != CategoryKind.INCOME) {
                continue;
            }
            categoryEntries.add(
                    new Entry(
                            firstDayInRange(t.month(), range.from()),
                            t.categoryKey(),
                            null,
                            null,
                            t.amount(),
                            0));
        }
        List<Entry> payerEntries = new ArrayList<>(payerMonths.size());
        for (ReportTotals.IncomePayerMonthRow r : payerMonths) {
            String payerKey = r.merchantKey() == null ? NO_PAYER_KEY : r.merchantKey();
            payerEntries.add(
                    new Entry(
                            firstDayInRange(r.month(), range.from()),
                            null,
                            payerKey,
                            r.merchant(),
                            r.amount(),
                            r.count()));
        }
        return build(range, range.to(), unit, endOf, categoryEntries, payerEntries);
    }

    private static LocalDate firstDayInRange(YearMonth month, LocalDate from) {
        LocalDate first = month.atDay(1);
        return first.isBefore(from) ? from : first;
    }

    private static IncomeReport build(
            ReportRange range,
            LocalDate last,
            IncomeSpendingBuckets.Unit unit,
            UnaryOperator<LocalDate> endOf,
            List<Entry> categoryEntries,
            List<Entry> payerEntries) {
        Map<String, BigDecimal> catTotals = new TreeMap<>();
        Map<String, BigDecimal> payerTotals = new TreeMap<>();
        Map<String, String> payerNames = new HashMap<>();
        Map<String, Integer> payerCounts = new HashMap<>();
        BigDecimal grandTotal = BigDecimal.ZERO;

        for (Entry e : categoryEntries) {
            catTotals.merge(e.categoryKey(), e.amount(), BigDecimal::add);
            grandTotal = grandTotal.add(e.amount());
        }
        for (Entry e : payerEntries) {
            payerTotals.merge(e.payerKey(), e.amount(), BigDecimal::add);
            payerCounts.merge(e.payerKey(), e.count(), Integer::sum);
            if (!NO_PAYER_KEY.equals(e.payerKey())
                    && e.merchant() != null
                    && !e.merchant().isBlank()) {
                payerNames.put(e.payerKey(), e.merchant());
            }
        }

        Set<String> activeCategories = new HashSet<>();
        Set<String> activePayers = new HashSet<>();
        List<Bucket> buckets = new ArrayList<>();
        LocalDate start = range.from();
        while (!start.isAfter(last)) {
            LocalDate end = endOf.apply(start);
            if (end.isAfter(last)) {
                end = last;
            }
            if (start.isAfter(range.to())) {
                buckets.add(new Bucket(start, end, null, null, null));
            } else {
                Map<String, BigDecimal> bucketCatRaw = new TreeMap<>();
                Map<String, BigDecimal> bucketPayerRaw = new TreeMap<>();
                BigDecimal bucketTotal = BigDecimal.ZERO;
                for (Entry e : categoryEntries) {
                    if (!e.date().isBefore(start) && !e.date().isAfter(end)) {
                        bucketCatRaw.merge(e.categoryKey(), e.amount(), BigDecimal::add);
                        bucketTotal = bucketTotal.add(e.amount());
                    }
                }
                for (Entry e : payerEntries) {
                    if (!e.date().isBefore(start) && !e.date().isAfter(end)) {
                        bucketPayerRaw.merge(e.payerKey(), e.amount(), BigDecimal::add);
                    }
                }
                Map<String, BigDecimal> bucketCat = nonZeroRounded(bucketCatRaw, activeCategories);
                Map<String, BigDecimal> bucketPayer = nonZeroRounded(bucketPayerRaw, activePayers);
                buckets.add(
                        new Bucket(
                                start, end, bucketCat, bucketPayer, ReportMath.round(bucketTotal)));
            }
            start = end.plusDays(1);
        }

        List<CategoryLine> byCategory = new ArrayList<>();
        catTotals.forEach(
                (key, amount) -> {
                    BigDecimal rounded = ReportMath.round(amount);
                    if (rounded.signum() != 0 || activeCategories.contains(key)) {
                        byCategory.add(new CategoryLine(key, rounded));
                    }
                });
        byCategory.sort(
                Comparator.comparing(CategoryLine::amount)
                        .reversed()
                        .thenComparing(CategoryLine::key));

        List<PayerLine> byPayer = new ArrayList<>();
        payerTotals.forEach(
                (key, amount) -> {
                    BigDecimal rounded = ReportMath.round(amount);
                    if (rounded.signum() != 0 || activePayers.contains(key)) {
                        boolean noPayer = NO_PAYER_KEY.equals(key);
                        byPayer.add(
                                new PayerLine(
                                        noPayer ? null : key,
                                        noPayer ? null : payerNames.get(key),
                                        rounded,
                                        payerCounts.getOrDefault(key, 0)));
                    }
                });
        byPayer.sort(
                Comparator.comparing(PayerLine::amount)
                        .reversed()
                        .thenComparing(
                                PayerLine::merchantKey,
                                Comparator.nullsLast(Comparator.naturalOrder())));

        return new IncomeReport(ReportMath.round(grandTotal), unit, byCategory, byPayer, buckets);
    }

    private static Map<String, BigDecimal> nonZeroRounded(
            Map<String, BigDecimal> raw, Set<String> active) {
        Map<String, BigDecimal> out = new TreeMap<>();
        raw.forEach(
                (k, v) -> {
                    BigDecimal rounded = ReportMath.round(v);
                    if (rounded.signum() != 0) {
                        out.put(k, rounded);
                        active.add(k);
                    }
                });
        return out;
    }
}
