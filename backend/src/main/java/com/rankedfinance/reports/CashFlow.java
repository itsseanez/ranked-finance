package com.rankedfinance.reports;

import java.math.BigDecimal;
import java.util.List;

/**
 * Where money came from and where it went. Sources and uses always sum to the same amount. {@code
 * savingsRate} is a whole percent, null when there is no income.
 */
public record CashFlow(
        List<Flow> sources,
        List<Flow> uses,
        BigDecimal income,
        BigDecimal spending,
        BigDecimal invested,
        BigDecimal saved,
        BigDecimal keptInCash,
        BigDecimal fromSavings,
        Integer savingsRate,
        boolean noIncome) {

    public record Flow(String key, BigDecimal amount) {}
}
