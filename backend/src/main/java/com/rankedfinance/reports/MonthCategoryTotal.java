package com.rankedfinance.reports;

import com.rankedfinance.categories.CategoryKind;
import java.math.BigDecimal;
import java.time.YearMonth;

/** One category's total for a month. The amount is signed as stored: money out is negative. */
public record MonthCategoryTotal(
        YearMonth month, String categoryKey, CategoryKind kind, BigDecimal amount) {}
