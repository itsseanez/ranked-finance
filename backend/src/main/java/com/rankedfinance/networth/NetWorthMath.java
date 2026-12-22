package com.rankedfinance.networth;

import java.math.BigDecimal;

/** The rule of net worth that needs no database: an account's sign. */
public final class NetWorthMath {

    private NetWorthMath() {}

    /** Debts are stored as positive balances and subtracted; everything else is added. */
    public static BigDecimal signed(String kind, BigDecimal balance) {
        return "debt".equals(kind) ? balance.negate() : balance;
    }
}
