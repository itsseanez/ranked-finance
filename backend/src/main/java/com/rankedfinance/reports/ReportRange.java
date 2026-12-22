package com.rankedfinance.reports;

import com.rankedfinance.errors.ApiException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * The dates a report covers, both ends included. Built from the {@code range} query value and the
 * owner's date; never reads the clock.
 */
public record ReportRange(String key, LocalDate from, LocalDate to) {

    private static final String DEFAULT_KEY = "last_12_months";
    private static final String BAD_RANGE =
            "Pick a start date on or before the end date, and no later than today.";

    public static ReportRange parse(String value, LocalDate today) {
        String v = value == null || value.isBlank() ? DEFAULT_KEY : value.trim();
        YearMonth thisMonth = YearMonth.from(today);
        try {
            switch (v) {
                case "this_month":
                    return new ReportRange(v, thisMonth.atDay(1), today);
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
            if (v.startsWith("year:")) {
                int year = Integer.parseInt(v.substring(5));
                LocalDate from = LocalDate.of(year, 1, 1);
                LocalDate end = LocalDate.of(year, 12, 31);
                if (from.isAfter(today)) {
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
                if (from.isAfter(to) || to.isAfter(today)) {
                    throw bad();
                }
                return new ReportRange(v, from, to);
            }
        } catch (DateTimeParseException | NumberFormatException e) {
            throw bad();
        }
        throw bad();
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
     * True when {@code from} is a 1st and {@code to} is a month's last day, or the range runs up to
     * today (this month, year to date, or the current year), which the key tells us because this
     * record doesn't hold today.
     */
    public boolean wholeMonths() {
        if (from.getDayOfMonth() != 1) {
            return false;
        }
        if (to.equals(YearMonth.from(to).atEndOfMonth())) {
            return true;
        }
        return key.equals("this_month") || key.equals("ytd") || key.startsWith("year:");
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
