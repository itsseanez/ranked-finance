package com.rankedfinance.networth;

import java.time.LocalDate;

/**
 * One chart point. derived means some account's balance that day was worked back from transactions.
 */
public record NetWorthPoint(LocalDate date, String value, boolean derived) {}
