package com.rankedfinance.reports;

import com.rankedfinance.categories.CategoryKind;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Income against spending split into days, weeks, months, or years, whichever suits the range's
 * length. Pure: a range and amounts in, buckets out; it never reads the clock (the range is already
 * cut at the household's today). Sums are exact and rounded to cents only on the way out.
 */
public final class IncomeSpendingBuckets {

    /** Custom ranges up to this many days go by day. */
    static final long DAY_MAX_DAYS = 31;

    /** Longer ones up to this many days go by week. */
    static final long WEEK_MAX_DAYS = 92;

    /** Longer ones touching up to this many calendar months go by month, the rest by year. */
    static final int MONTH_MAX_MONTHS = 36;

    public enum Unit {
        DAY,
        WEEK,
        MONTH,
        YEAR
    }

    /**
     * One bucket, both ends included. {@code savedSoFar} is income minus spending added up from the
     * range's start. Every amount is null when the bucket starts after today. {@code savingsRate}
     * is only for months and years, and null with no income.
     */
    public record Bucket(
            LocalDate start,
            LocalDate end,
            BigDecimal income,
            BigDecimal spending,
            BigDecimal saved,
            BigDecimal savedSoFar,
            Integer savingsRate) {}

    private IncomeSpendingBuckets() {}

    public static Unit unitOf(ReportRange range) {
        return switch (SpendingPace.periodOf(range.key())) {
            case MONTH -> Unit.DAY;
            case QUARTER -> Unit.WEEK;
            case YEAR, TWELVE_MONTHS -> Unit.MONTH;
            case CUSTOM -> {
                long days = ChronoUnit.DAYS.between(range.from(), range.to()) + 1;
                if (days <= DAY_MAX_DAYS) {
                    yield Unit.DAY;
                }
                if (days <= WEEK_MAX_DAYS) {
                    yield Unit.WEEK;
                }
                yield range.months().size() <= MONTH_MAX_MONTHS ? Unit.MONTH : Unit.YEAR;
            }
        };
    }

    /**
     * Days, or weeks from Monday cut at the period's edges. A month or quarter still running goes
     * on to its calendar end, so the axis can show the days to come. Days missing from {@code days}
     * had no income or spending.
     */
    public static List<Bucket> fromDays(ReportRange range, List<DayFlow> days) {
        // A UnaryOperator is a function whose result has its argument's type: here, a bucket's
        // first day in, its last day out.
        UnaryOperator<LocalDate> endOf =
                unitOf(range) == Unit.DAY
                        ? start -> start
                        : start -> start.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
        return build(range, SpendingPace.fullPeriod(range).to(), endOf, days, false);
    }

    /** Calendar months or years, the first and last holding only the days inside the range. */
    public static List<Bucket> fromMonths(ReportRange range, List<MonthCategoryTotal> totals) {
        UnaryOperator<LocalDate> endOf =
                unitOf(range) == Unit.YEAR
                        ? start -> start.with(TemporalAdjusters.lastDayOfYear())
                        : start -> start.with(TemporalAdjusters.lastDayOfMonth());
        List<DayFlow> flows = new ArrayList<>();
        for (MonthCategoryTotal t : totals) {
            // Any day of the month inside the range lands the month in its bucket.
            LocalDate date = firstDayInRange(t.month(), range.from());
            if (t.kind() == CategoryKind.INCOME) {
                flows.add(new DayFlow(date, t.amount(), BigDecimal.ZERO));
            } else if (t.kind() == CategoryKind.SPENDING) {
                flows.add(new DayFlow(date, BigDecimal.ZERO, t.amount().negate()));
            }
        }
        return build(range, range.to(), endOf, flows, true);
    }

    private static LocalDate firstDayInRange(YearMonth month, LocalDate from) {
        LocalDate first = month.atDay(1);
        return first.isBefore(from) ? from : first;
    }

    private static List<Bucket> build(
            ReportRange range,
            LocalDate last,
            UnaryOperator<LocalDate> endOf,
            List<DayFlow> flows,
            boolean withRate) {
        List<Bucket> out = new ArrayList<>();
        BigDecimal soFar = BigDecimal.ZERO;
        LocalDate start = range.from();
        while (!start.isAfter(last)) {
            LocalDate end = endOf.apply(start);
            if (end.isAfter(last)) {
                end = last;
            }
            if (start.isAfter(range.to())) {
                out.add(new Bucket(start, end, null, null, null, null, null));
            } else {
                BigDecimal income = BigDecimal.ZERO;
                BigDecimal spending = BigDecimal.ZERO;
                for (DayFlow f : flows) {
                    if (!f.date().isBefore(start) && !f.date().isAfter(end)) {
                        income = income.add(f.income());
                        spending = spending.add(f.spending());
                    }
                }
                BigDecimal saved = income.subtract(spending);
                soFar = soFar.add(saved);
                out.add(
                        new Bucket(
                                start,
                                end,
                                ReportMath.round(income),
                                ReportMath.round(spending),
                                ReportMath.round(saved),
                                ReportMath.round(soFar),
                                withRate && income.signum() > 0
                                        ? ReportMath.rate(saved, income)
                                        : null));
            }
            start = end.plusDays(1);
        }
        return out;
    }
}
