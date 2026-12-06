package com.rankedfinance.ranks;

import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;

/**
 * Whether a debt account counts as debt for the rank rules. A card paid off every month is a bill,
 * not debt; every other debt with a balance is debt. Pure: plain values in, a boolean out.
 */
public final class CardDebt {
    private CardDebt() {}

    public static boolean isDebt(
            DebtType type,
            BigDecimal balance,
            boolean paysInFull,
            BigDecimal lastStatementBalance,
            BigDecimal lastPaymentAmount,
            BigDecimal lastStatementInterest) {
        if (balance.signum() <= 0) {
            return false;
        }
        if (type != DebtType.CARD) {
            return true;
        }
        if (paysInFull) {
            return false;
        }
        if (lastStatementBalance != null && lastPaymentAmount != null) {
            boolean paidShort = lastPaymentAmount.compareTo(lastStatementBalance) < 0;
            boolean paidInterest =
                    lastStatementInterest != null && lastStatementInterest.signum() > 0;
            return paidShort || paidInterest;
        }
        return true;
    }
}
