package com.rankedfinance.reports;

import java.math.BigDecimal;

/** What was spent at one merchant. Spending is positive; a refund lowers it. */
public record MerchantTotal(String merchantKey, String merchant, BigDecimal spending, int count) {}
