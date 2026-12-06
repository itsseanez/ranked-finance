package com.rankedfinance.networth;

import com.rankedfinance.accounts.AccountKind;
import java.math.BigDecimal;
import java.util.Locale;

/** The two rules of net worth that need no database: which group a kind is in, and its sign. */
public final class NetWorthMath {

    private NetWorthMath() {}

    /** Debts are stored as positive balances and subtracted; everything else is added. */
    public static BigDecimal signed(String kind, BigDecimal balance) {
        return "debt".equals(kind) ? balance.negate() : balance;
    }

    /** The Home card an account kind belongs to: cash, investments, liabilities, or property. */
    public static String group(String kind) {
        return AccountKind.valueOf(kind.toUpperCase(Locale.ROOT)).group();
    }
}
