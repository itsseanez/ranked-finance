package com.rankedfinance.networth;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;

/**
 * Pure math for the accounts panel's 30-day sparklines: the daily series and its percent change.
 */
public final class Sparklines {

    private Sparklines() {}

    /**
     * The change from the first point to the last, as a percent with one decimal ("-24.0"). Null
     * when there are fewer than two points, or the first is zero and the last is not (no base to
     * measure from). Dividing by the absolute first value keeps a shrinking debt negative.
     */
    public static String percent(List<BigDecimal> points) {
        if (points.size() < 2) {
            return null;
        }
        BigDecimal first = points.getFirst();
        BigDecimal last = points.getLast();
        if (first.signum() == 0) {
            return last.signum() == 0 ? "0.0" : null;
        }
        // A generous scale keeps the division exact enough that the final HALF_UP step is right.
        BigDecimal ratio = last.subtract(first).divide(first.abs(), MathContext.DECIMAL128);
        return ratio.movePointRight(2).setScale(1, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * One value per day from {@code from} through the day before {@code to}, carrying the last
     * known snapshot forward over gaps, then {@code live} for {@code to}. If no snapshot exists on
     * or before {@code from}, the series starts at the first snapshot after it. With a null {@code
     * live}, the last carried value stands in for {@code to}.
     */
    public static List<BigDecimal> fill(
            LocalDate from,
            LocalDate to,
            NavigableMap<LocalDate, BigDecimal> snapshots,
            BigDecimal live) {
        List<BigDecimal> result = new ArrayList<>();
        // floorEntry(day) is the entry with the greatest date on or before day (or null), which is
        // exactly "the last known value as of that day".
        LocalDate start = snapshots.floorEntry(from) != null ? from : snapshots.ceilingKey(from);
        if (start != null) {
            for (LocalDate day = start; day.isBefore(to); day = day.plusDays(1)) {
                result.add(snapshots.floorEntry(day).getValue());
            }
        }
        if (live != null) {
            result.add(live);
        } else {
            Map.Entry<LocalDate, BigDecimal> carried = snapshots.floorEntry(to);
            if (carried != null) {
                result.add(carried.getValue());
            }
        }
        return result;
    }
}
