package com.rankedfinance.categories;

/**
 * One month of an account's money, over the whole month. Amounts are decimal strings (ADR 0017);
 * moneyOut is a positive amount.
 */
public record MonthFlow(String month, String moneyIn, String moneyOut, int count) {}
