package com.rankedfinance.plan;

/**
 * One of the biggest spending categories, over the months the spending guard read.
 *
 * @param name the category's name to show
 * @param sharePercent its whole-percent share of the average spending, 0 to 100
 */
public record CategoryAmountView(String key, String name, String monthlyAmount, int sharePercent) {}
