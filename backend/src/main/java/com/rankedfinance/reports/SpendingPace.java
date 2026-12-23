package com.rankedfinance.reports;

import com.rankedfinance.categories.CategoryKind;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Spending's running total through a period beside the previous period's, lined up by position: day
 * 1 with day 1 (months, quarters, short custom ranges) or month 1 with month 1 (years, the last 12
 * months, long custom ranges). Pure: spending amounts and ranges in, points out; it never reads the
 * clock (the range is already cut at the owner's today). Spending is positive and a refund lowers
 * it, so a running total can dip. Sums are exact and rounded to cents only on the way out.
 */
public final class SpendingPace {

    /** Custom ranges up to this many days get a point per day; longer ones a point per month. */
    static final long DAILY_MAX_DAYS = 92;

    /** What kind of period the range is, which decides its previous period and granularity. */
    public enum Period {
        MONTH,
        QUARTER,
        YEAR,
        TWELVE_MONTHS,
        CUSTOM
    }

    public enum Granularity {
        DAY,
        MONTH
    }

    /**
     * One position. {@code date} is the current period's day ({@code YYYY-MM-DD}) or month ({@code
     * YYYY-MM}) at this position, also after today, and null past the period's end; {@code
     * previousDate} likewise for the previous period. {@code current} is null after today or past
     * the period's end; {@code previous} past the previous period's end or with no previous line.
     */
    public record Point(
            int position,
            String date,
            String previousDate,
            BigDecimal current,
            BigDecimal previous) {}

    /**
     * The whole line pair and its summary. {@code through} is the last counted day or month; {@code
     * previousAtSamePoint} is the previous running total at the same position (or the previous
     * period's whole total when it is shorter). A custom range is always whole and its previous
     * window has the same number of days, so it compares with the whole previous window, however
     * many calendar months each touches. It and {@code difference} (current minus previous) are
     * null when there is no previous line.
     */
    public record Pace(
            Period period,
            Granularity granularity,
            List<Point> points,
            String through,
            BigDecimal currentToDate,
            BigDecimal previousAtSamePoint,
            BigDecimal difference,
            ReportRange previousRange,
            long previousDays) {}

    private SpendingPace() {}

    public static Period periodOf(String rangeKey) {
        if (rangeKey.equals("this_month")
                || rangeKey.equals("last_month")
                || rangeKey.startsWith("month:")) {
            return Period.MONTH;
        }
        if (rangeKey.equals("this_quarter") || rangeKey.startsWith("quarter:")) {
            return Period.QUARTER;
        }
        if (rangeKey.equals("ytd") || rangeKey.startsWith("year:")) {
            return Period.YEAR;
        }
        if (rangeKey.equals("last_12_months")) {
            return Period.TWELVE_MONTHS;
        }
        return Period.CUSTOM;
    }

    /**
     * The whole previous calendar period of the same kind (a month cut at today still compares with
     * the whole previous month); a custom range compares with the same number of days just before
     * it. Not {@link ReportRange#previous}, which is always the same number of days.
     */
    public static ReportRange previous(ReportRange range) {
        LocalDate from = range.from();
        return switch (periodOf(range.key())) {
            case MONTH -> {
                YearMonth last = YearMonth.from(from).minusMonths(1);
                yield new ReportRange(range.key(), last.atDay(1), last.atEndOfMonth());
            }
            case QUARTER -> new ReportRange(range.key(), from.minusMonths(3), from.minusDays(1));
            case YEAR ->
                    new ReportRange(
                            range.key(),
                            LocalDate.of(from.getYear() - 1, 1, 1),
                            LocalDate.of(from.getYear() - 1, 12, 31));
            case TWELVE_MONTHS ->
                    new ReportRange(range.key(), from.minusMonths(12), from.minusDays(1));
            case CUSTOM -> range.previous();
        };
    }

    public static Granularity granularity(ReportRange range) {
        return switch (periodOf(range.key())) {
            case MONTH, QUARTER -> Granularity.DAY;
            case YEAR, TWELVE_MONTHS -> Granularity.MONTH;
            case CUSTOM -> days(range) <= DAILY_MAX_DAYS ? Granularity.DAY : Granularity.MONTH;
        };
    }

    /**
     * The current period at its full length, after today too, so the axis can name days still to
     * come. A custom range and the last 12 months already are whole.
     */
    static ReportRange fullPeriod(ReportRange range) {
        LocalDate from = range.from();
        return switch (periodOf(range.key())) {
            case MONTH -> new ReportRange(range.key(), from, YearMonth.from(from).atEndOfMonth());
            case QUARTER -> new ReportRange(range.key(), from, from.plusMonths(3).minusDays(1));
            case YEAR -> new ReportRange(range.key(), from, LocalDate.of(from.getYear(), 12, 31));
            case TWELVE_MONTHS, CUSTOM -> range;
        };
    }

    /**
     * A point per day. {@code previousByDay} is null when there is no history that far back, which
     * leaves out the previous line. Days missing from either map spent nothing.
     */
    public static Pace daily(
            ReportRange current,
            Map<LocalDate, BigDecimal> currentByDay,
            Map<LocalDate, BigDecimal> previousByDay) {
        ReportRange previous = previous(current);
        return build(
                current,
                previous,
                Granularity.DAY,
                days(current.from(), current.to()),
                days(fullPeriod(current).from(), fullPeriod(current).to()),
                days(previous.from(), previous.to()),
                currentByDay,
                previousByDay,
                null,
                LocalDate::toString);
    }

    /**
     * A point per calendar month each range touches (a partly covered month is one point). {@code
     * previousByMonth} is null when there is no history that far back.
     */
    public static Pace monthly(
            ReportRange current,
            Map<YearMonth, BigDecimal> currentByMonth,
            Map<YearMonth, BigDecimal> previousByMonth) {
        return monthly(current, currentByMonth, previousByMonth, null);
    }

    /**
     * For a year cut partway through a month (a running year ending today): last year's same month
     * from its 1st to the same day (clamped to that month's length). Empty for any other range,
     * whose months are whole or whose windows are compared whole.
     */
    public static Optional<ReportRange> previousMonthToDate(ReportRange current) {
        LocalDate to = current.to();
        if (periodOf(current.key()) != Period.YEAR
                || to.equals(YearMonth.from(to).atEndOfMonth())) {
            return Optional.empty();
        }
        YearMonth month = YearMonth.from(to).minusYears(1);
        int day = Math.min(to.getDayOfMonth(), month.lengthOfMonth());
        return Optional.of(new ReportRange(current.key(), month.atDay(1), month.atDay(day)));
    }

    /**
     * The same, with {@code previousMonthToDate}: last year's spending over {@link
     * #previousMonthToDate}'s days, or null when it has none. With it, the summary compares a
     * running year with last year up to the same day (whole months before, plus that partial
     * month); the line still shows last year's whole months.
     */
    public static Pace monthly(
            ReportRange current,
            Map<YearMonth, BigDecimal> currentByMonth,
            Map<YearMonth, BigDecimal> previousByMonth,
            BigDecimal previousMonthToDate) {
        ReportRange previous = previous(current);
        return build(
                current,
                previous,
                Granularity.MONTH,
                current.months(),
                fullPeriod(current).months(),
                previous.months(),
                currentByMonth,
                previousByMonth,
                previousMonthToDate,
                YearMonth::toString);
    }

    /** Each month's spending (positive; refunds lower it) from month x category totals. */
    public static Map<YearMonth, BigDecimal> spendingByMonth(List<MonthCategoryTotal> totals) {
        Map<YearMonth, BigDecimal> out = new TreeMap<>();
        for (MonthCategoryTotal t : totals) {
            if (t.kind() == CategoryKind.SPENDING) {
                out.merge(t.month(), t.amount().negate(), BigDecimal::add);
            }
        }
        return out;
    }

    // <K> makes this generic over the bucket type (LocalDate or YearMonth), like a TypeScript
    // generic; Function<K, String> is a function from a bucket to its label.
    private static <K> Pace build(
            ReportRange current,
            ReportRange previous,
            Granularity granularity,
            List<K> counted,
            List<K> full,
            List<K> before,
            Map<K, BigDecimal> currentAmounts,
            Map<K, BigDecimal> previousAmounts,
            BigDecimal previousPartialLast,
            Function<K, String> label) {
        boolean hasPrevious = previousAmounts != null;
        List<BigDecimal> currentRunning = running(counted, currentAmounts);
        List<BigDecimal> previousRunning =
                hasPrevious ? running(before, previousAmounts) : List.of();

        // The axis runs to the end of the current period (and of the previous one, if longer),
        // even when neither line reaches it.
        int size = Math.max(full.size(), previousRunning.size());
        List<Point> points = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            points.add(
                    new Point(
                            i + 1,
                            i < full.size() ? label.apply(full.get(i)) : null,
                            i < previousRunning.size() ? label.apply(before.get(i)) : null,
                            i < currentRunning.size() ? round(currentRunning.get(i)) : null,
                            i < previousRunning.size() ? round(previousRunning.get(i)) : null));
        }

        BigDecimal toDate = currentRunning.getLast();
        BigDecimal samePoint = null;
        BigDecimal difference = null;
        if (!previousRunning.isEmpty()) {
            boolean sameDays = periodOf(current.key()) == Period.CUSTOM;
            int at =
                    sameDays
                            ? previousRunning.size() - 1
                            : Math.min(currentRunning.size(), previousRunning.size()) - 1;
            samePoint = previousRunning.get(at);
            if (previousPartialLast != null && at == currentRunning.size() - 1) {
                // The current last bucket is partial: whole previous buckets before it, plus the
                // previous bucket's part up to the same day.
                BigDecimal wholeBefore = at == 0 ? BigDecimal.ZERO : previousRunning.get(at - 1);
                samePoint = wholeBefore.add(previousPartialLast);
            }
            difference = round(toDate.subtract(samePoint));
        }
        return new Pace(
                periodOf(current.key()),
                granularity,
                points,
                label.apply(counted.getLast()),
                round(toDate),
                samePoint == null ? null : round(samePoint),
                difference,
                previous,
                days(previous));
    }

    private static <K> List<BigDecimal> running(List<K> buckets, Map<K, BigDecimal> amounts) {
        List<BigDecimal> out = new ArrayList<>(buckets.size());
        BigDecimal sum = BigDecimal.ZERO;
        for (K bucket : buckets) {
            sum = sum.add(amounts.getOrDefault(bucket, BigDecimal.ZERO));
            out.add(sum);
        }
        return out;
    }

    private static List<LocalDate> days(LocalDate from, LocalDate to) {
        // datesUntil streams the days up to (not including) its end, like a range() helper.
        return from.datesUntil(to.plusDays(1)).toList();
    }

    private static long days(ReportRange range) {
        return ChronoUnit.DAYS.between(range.from(), range.to()) + 1;
    }

    private static BigDecimal round(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
