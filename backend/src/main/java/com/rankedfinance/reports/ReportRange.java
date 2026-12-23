package com.rankedfinance.reports;

import com.rankedfinance.errors.ApiException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The dates a report covers, both ends included. Built from the {@code range} query value and the
 * owner's date; never reads the clock.
 */
public record ReportRange(String key, LocalDate from, LocalDate to) {

    private static final String DEFAULT_KEY = "last_12_months";

    /** No report starts before this; older dates are typos, not history. */
    static final LocalDate EARLIEST = LocalDate.of(1900, 1, 1);

    /** {@code month:2026-12}: a calendar month. */
    private static final Pattern MONTH = Pattern.compile("month:(\\d{4})-(\\d{2})");

    /** {@code quarter:2026-Q4}: a calendar quarter (Q1 is January to March). */
    private static final Pattern QUARTER = Pattern.compile("quarter:(\\d{4})-Q([1-4])");

    private static final String BAD_RANGE =
            "Pick a start date on or before the end date, and no later than today.";

    public static ReportRange parse(String value, LocalDate today) {
        String v = value == null || value.isBlank() ? DEFAULT_KEY : value.trim();
        YearMonth thisMonth = YearMonth.from(today);
        try {
            switch (v) {
                case "this_month":
                    return new ReportRange(v, thisMonth.atDay(1), today);
                case "this_quarter":
                    return new ReportRange(v, quarterStart(today), today);
                case "last_month":
                    YearMonth last = thisMonth.minusMonths(1);
                    return new ReportRange(v, last.atDay(1), last.atEndOfMonth());
                case "ytd":
                    return new ReportRange(v, LocalDate.of(today.getYear(), 1, 1), today);
                case DEFAULT_KEY:
                    return new ReportRange(
                            v,
                            thisMonth.minusMonths(12).atDay(1),
                            thisMonth.minusMonths(1).atEndOfMonth());
                default:
                    break;
            }
            // A Matcher holds one match attempt; matches() asks whether the whole string fits.
            Matcher month = MONTH.matcher(v);
            if (month.matches()) {
                YearMonth ym =
                        YearMonth.of(
                                Integer.parseInt(month.group(1)), Integer.parseInt(month.group(2)));
                return period(v, ym.atDay(1), ym.atEndOfMonth(), today);
            }
            Matcher quarter = QUARTER.matcher(v);
            if (quarter.matches()) {
                int year = Integer.parseInt(quarter.group(1));
                int firstMonth = (Integer.parseInt(quarter.group(2)) - 1) * 3 + 1;
                YearMonth start = YearMonth.of(year, firstMonth);
                return period(v, start.atDay(1), start.plusMonths(2).atEndOfMonth(), today);
            }
            if (v.startsWith("year:")) {
                int year = Integer.parseInt(v.substring(5));
                LocalDate from = LocalDate.of(year, 1, 1);
                LocalDate end = LocalDate.of(year, 12, 31);
                if (from.isAfter(today) || from.isBefore(EARLIEST)) {
                    throw bad();
                }
                return new ReportRange(v, from, end.isAfter(today) ? today : end);
            }
            if (v.startsWith("custom:")) {
                String[] parts = v.substring(7).split("\\.\\.", -1);
                if (parts.length != 2) {
                    throw bad();
                }
                LocalDate from = LocalDate.parse(parts[0]);
                LocalDate to = LocalDate.parse(parts[1]);
                if (from.isAfter(to) || to.isAfter(today) || from.isBefore(EARLIEST)) {
                    throw bad();
                }
                return new ReportRange(v, from, to);
            }
        } catch (DateTimeException | NumberFormatException e) {
            // DateTimeException covers parse errors and years LocalDate can't hold.
            throw bad();
        }
        throw bad();
    }

    /**
     * A whole calendar period, cut off at today so future-dated rows don't count. One that starts
     * after today or before 1900 is refused.
     */
    private static ReportRange period(String key, LocalDate from, LocalDate end, LocalDate today) {
        if (from.isAfter(today) || from.isBefore(EARLIEST)) {
            throw bad();
        }
        return new ReportRange(key, from, end.isAfter(today) ? today : end);
    }

    /** The first day of the calendar quarter holding {@code day}. */
    private static LocalDate quarterStart(LocalDate day) {
        int firstMonth = (day.getMonthValue() - 1) / 3 * 3 + 1;
        return LocalDate.of(day.getYear(), firstMonth, 1);
    }

    private static ApiException bad() {
        return ApiException.invalidField("range", BAD_RANGE);
    }

    /** The same number of days, ending the day before {@code from}. */
    public ReportRange previous() {
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        LocalDate previousTo = from.minusDays(1);
        return new ReportRange(key, previousTo.minusDays(days - 1), previousTo);
    }

    /**
     * The calendar months wholly inside the range (from a 1st to a month's last day), as one range,
     * or empty when no month is. Unfiltered reports read these from {@code monthly_totals}.
     */
    public Optional<ReportRange> wholeMonthPart() {
        YearMonth first = YearMonth.from(from);
        if (from.getDayOfMonth() != 1) {
            first = first.plusMonths(1);
        }
        YearMonth last = YearMonth.from(to);
        if (!to.equals(last.atEndOfMonth())) {
            last = last.minusMonths(1);
        }
        if (first.isAfter(last)) {
            return Optional.empty();
        }
        return Optional.of(new ReportRange(key, first.atDay(1), last.atEndOfMonth()));
    }

    /**
     * The days of partly covered months at either end (a start month that doesn't begin on the 1st,
     * an end month that stops before its last day, such as the current month ending today), in date
     * order. Together with {@link #wholeMonthPart} they cover the range exactly once.
     */
    public List<ReportRange> edgeParts() {
        List<ReportRange> edges = new ArrayList<>();
        YearMonth start = YearMonth.from(from);
        YearMonth end = YearMonth.from(to);
        boolean startPartial = from.getDayOfMonth() != 1;
        boolean endPartial = !to.equals(end.atEndOfMonth());
        if (startPartial) {
            LocalDate startEnd = start.equals(end) ? to : start.atEndOfMonth();
            edges.add(new ReportRange(key, from, startEnd));
        }
        if (endPartial && !(startPartial && start.equals(end))) {
            LocalDate endStart = start.equals(end) ? from : end.atDay(1);
            edges.add(new ReportRange(key, endStart, to));
        }
        return edges;
    }

    /** The calendar months the range touches; a partial month counts as one. */
    public List<YearMonth> months() {
        List<YearMonth> months = new ArrayList<>();
        for (YearMonth m = YearMonth.from(from);
                !m.isAfter(YearMonth.from(to));
                m = m.plusMonths(1)) {
            months.add(m);
        }
        return months;
    }
}
