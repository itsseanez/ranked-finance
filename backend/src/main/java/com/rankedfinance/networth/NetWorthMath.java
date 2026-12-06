package com.rankedfinance.networth;

import java.math.BigDecimal;

/** The two rules of net worth that need no database: which group a kind is in, and its sign. */
public final class NetWorthMath {

    private NetWorthMath() {}

    /** Debts are stored as positive balances and subtracted; everything else is added. */
    public static BigDecimal signed(String kind, BigDecimal balance) {
        return "debt".equals(kind) ? balance.negate() : balance;
    }

    /** The Home card an account kind belongs to: cash, investments, liabilities, or property. */
    public static String group(String kind) {
        return switch (kind) {
            case "cash" -> "cash";
            case "investment", "retirement", "hsa", "crypto" -> "investments";
            case "debt" -> "liabilities";
            case "property", "other_asset" -> "property";
            default -> throw new IllegalArgumentException("Unknown account kind: " + kind);
        };
    }
}
