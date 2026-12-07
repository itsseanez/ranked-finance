package com.rankedfinance.ranks;

import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One day's real numbers, everything {@link RankEvaluator} needs to decide a rank. Every balance
 * comes from counted accounts only; nothing here is an estimate.
 *
 * @param emergencyFund counted cash accounts marked as the emergency fund
 * @param brokerage counted taxable investment balances
 * @param monthlySpending the median month from {@code SpendingMonths}; empty when there is not
 *     enough history
 * @param monthlySpendingWithoutDebtPayments the same, leaving out non-mortgage debt payments
 * @param income income over the rules' window (90 days as shipped)
 * @param invested money invested over the same window
 * @param investedAssets counted cash, investment, retirement, HSA, and crypto balances
 */
public record RankFacts(
        boolean hasCountedAccount,
        boolean hasEmergencyFundAccount,
        BigDecimal emergencyFund,
        BigDecimal brokerage,
        List<Debt> debts,
        Optional<BigDecimal> monthlySpending,
        Optional<BigDecimal> monthlySpendingWithoutDebtPayments,
        BigDecimal income,
        BigDecimal invested,
        BigDecimal netWorth,
        BigDecimal investedAssets) {

    // A compact constructor runs before the fields are set, like a constructor body in a JS class.
    // List.copyOf makes the list read-only, so facts can't change after they're built.
    public RankFacts {
        debts = List.copyOf(debts);
    }

    /**
     * One debt account.
     *
     * @param apr the yearly rate as a percentage such as 24.000; null when it isn't known
     * @param isDebt the answer from {@link CardDebt}: false for a card that is paid in full
     */
    public record Debt(
            UUID id, DebtType type, BigDecimal balance, BigDecimal apr, boolean isDebt) {}
}
