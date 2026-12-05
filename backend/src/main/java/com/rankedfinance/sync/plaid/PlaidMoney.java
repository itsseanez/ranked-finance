package com.rankedfinance.sync.plaid;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** The one place Plaid's long decimals become our money and APR scales. */
final class PlaidMoney {

    private PlaidMoney() {}

    /** Money: 2 decimal places, half-even (banker's rounding). Null stays null. */
    static BigDecimal cents(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_EVEN);
    }

    /** APR percentage: 3 decimal places to fit {@code numeric(6,3)}. Null stays null. */
    static BigDecimal apr(BigDecimal value) {
        return value == null ? null : value.setScale(3, RoundingMode.HALF_EVEN);
    }
}
