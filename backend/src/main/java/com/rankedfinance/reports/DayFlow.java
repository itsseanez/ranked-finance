package com.rankedfinance.reports;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One day's income (net) and spending (positive; a refund lowers it, so it can be negative). */
public record DayFlow(LocalDate date, BigDecimal income, BigDecimal spending) {}
