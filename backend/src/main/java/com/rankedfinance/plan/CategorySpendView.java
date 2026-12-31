package com.rankedfinance.plan;

/** A spending category to look at first, with what it comes to in an average month. */
public record CategorySpendView(String key, String name, String monthlyAmount) {}
