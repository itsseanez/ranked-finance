package com.rankedfinance.networth;

import com.rankedfinance.accounts.AccountGroups;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
import java.util.Locale;

/** The two rules of net worth that need no database: which group an account is in, and its sign. */
public final class NetWorthMath {

    private NetWorthMath() {}

    /** Debts are stored as positive balances and subtracted; everything else is added. */
    public static BigDecimal signed(String kind, BigDecimal balance) {
        return "debt".equals(kind) ? balance.negate() : balance;
    }

    /** The type section an account is in; debtType (lowercase, may be null) splits debt. */
    public static String group(String kind, String debtType) {
        return AccountGroups.of(
                AccountKind.valueOf(kind.toUpperCase(Locale.ROOT)),
                debtType == null ? null : DebtType.valueOf(debtType.toUpperCase(Locale.ROOT)));
    }
}
