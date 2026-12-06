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

    private static final BigDecimal MAX_APR = new BigDecimal("100");

    /**
     * APR percentage: 3 decimal places to fit {@code numeric(6,3)}. Null stays null, and so does
     * anything outside 0 to 100 (what accounts.apr allows): it's treated as no APR, so the owner is
     * asked for it instead of the whole sync failing.
     */
    static BigDecimal apr(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal rounded = value.setScale(3, RoundingMode.HALF_EVEN);
        if (rounded.signum() < 0 || rounded.compareTo(MAX_APR) > 0) {
            return null;
        }
        return rounded;
    }
}
