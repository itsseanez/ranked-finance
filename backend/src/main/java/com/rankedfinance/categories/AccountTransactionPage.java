package com.rankedfinance.categories;

import java.util.List;

/**
 * One page of an account's transactions, newest first, with the flow of every month on the page.
 * nextCursor is null at the end.
 */
public record AccountTransactionPage(
        List<TransactionRow> items, List<MonthFlow> months, String nextCursor) {}
