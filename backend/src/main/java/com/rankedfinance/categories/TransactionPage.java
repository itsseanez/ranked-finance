package com.rankedfinance.categories;

import java.util.List;

/** One page of rows; {@code next} is the cursor for the following page, or null at the end. */
public record TransactionPage(List<TransactionRow> items, String next) {}
