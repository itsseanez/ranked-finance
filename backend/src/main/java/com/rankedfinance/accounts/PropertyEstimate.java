package com.rankedfinance.accounts;

import java.math.BigDecimal;

/** An automated value for a home with the range the provider gives around it. */
public record PropertyEstimate(BigDecimal value, BigDecimal low, BigDecimal high) {}
