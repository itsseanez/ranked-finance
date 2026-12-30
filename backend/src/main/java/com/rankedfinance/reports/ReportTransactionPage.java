package com.rankedfinance.reports;

import com.rankedfinance.categories.TransactionRow;
import java.time.LocalDate;
import java.util.List;

/**
 * One page of a report's transactions, newest first, with the whole day's signed total for each
 * date that appears on the page. {@code next} is the cursor for the following page, or null at the
 * end.
 */
public record ReportTransactionPage(List<TransactionRow> items, List<DayTotal> days, String next) {

    public record DayTotal(LocalDate date, String total) {}
}
