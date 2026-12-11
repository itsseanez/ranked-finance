package com.rankedfinance.ranks;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
import java.time.LocalDate;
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
 * @param accounts every counted account that day, with or without a balance
 * @param investing income and money invested over Platinum's window; empty when the history doesn't
 *     reach back to the window's first day
 * @param investedAssets what Legend counts, from {@link LegendAssets}: counted cash, investment,
 *     retirement, HSA, and crypto balances, plus the equity in property other than the primary
 *     residence
 * @param investedAssetsAverage the mean of the daily invested-assets totals over Legend's window
 *     (the same as {@code investedAssets} when Legend reads only today)
 * @param unchosenPropertyId the {@code choose_primary_residence} condition from {@link
 *     LegendAssets#unchosenProperty}: the first counted property while the residence is unanswered,
 *     or null
 * @param unlinkedRentalId the {@code link_rental_loan} condition from {@link
 *     LegendAssets#unlinkedRental}: the first counted rental with no linked loan while a mortgage
 *     is linked to no property, or null. Both are computed from that day's counted accounts for
 *     every day, but only today's values are shown to the user (as the Ladder's hint); a past day's
 *     value is never read.
 */
public record RankFacts(
        boolean hasCountedAccount,
        boolean hasEmergencyFundAccount,
        BigDecimal emergencyFund,
        BigDecimal brokerage,
        List<Debt> debts,
        Optional<BigDecimal> monthlySpending,
        Optional<BigDecimal> monthlySpendingWithoutDebtPayments,
        List<FactAccount> accounts,
        Optional<HabitWindow> investing,
        BigDecimal netWorth,
        BigDecimal investedAssets,
        BigDecimal investedAssetsAverage,
        UUID unchosenPropertyId,
        UUID unlinkedRentalId) {

    // A compact constructor runs before the fields are set, like a constructor body in a JS class.
    // List.copyOf makes the list read-only, so facts can't change after they're built.
    public RankFacts {
        debts = List.copyOf(debts);
        accounts = List.copyOf(accounts);
    }

    /**
     * One debt account.
     *
     * @param apr the yearly rate as a percentage such as 24.000; null when it isn't known
     * @param isDebt the answer from {@link CardDebt}: false for a card that is paid in full
     */
    public record Debt(
            UUID id, DebtType type, BigDecimal balance, BigDecimal apr, boolean isDebt) {}

    /**
     * A counted account and whether its link is out of date.
     *
     * @param countsTowardLegend true when its balance feeds Legend's total (see {@link
     *     LegendAssets#counting}), so its staleness matters to Legend
     * @param stale true when a linked account hasn't synced lately; only ever true in today's
     *     facts, because the app keeps no history of sync health
     */
    public record FactAccount(
            UUID id,
            AccountKind kind,
            boolean emergencyFund,
            boolean countsTowardLegend,
            boolean stale) {

        /** Cash the user marked as the emergency fund. */
        boolean isEmergencyFundCash() {
            return kind == AccountKind.CASH && emergencyFund;
        }
    }

    /** Income and money invested over {@code from} through {@code to}, both days included. */
    public record HabitWindow(
            LocalDate from, LocalDate to, BigDecimal income, BigDecimal invested) {}
}
