package com.rankedfinance.reports;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Aggregate figures for the exact transactions behind a report tab (or a chart click). Amounts are
 * scale-2 decimal strings; {@code spending} and {@code invested} are positive for money out. {@code
 * largest} and {@code average} are null when {@code count} is zero.
 */
public record TransactionSummary(
        int count,
        Largest largest,
        String average,
        String income,
        String spending,
        String invested) {

    public record Largest(UUID id, String merchant, LocalDate date, String amount) {}

    static TransactionSummary empty() {
        return new TransactionSummary(0, null, null, "0.00", "0.00", "0.00");
    }
}
