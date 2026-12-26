package com.rankedfinance.peers;

import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Debt-to-income and debt payments to income, against the household's income before tax (spec,
 * Debt-to-income with income before tax). Pure.
 */
final class PeerRatios {

    /** The app categories that are debt payments, matching SCF's payment components. */
    static final Set<String> DEBT_PAYMENT_CATEGORIES =
            Set.of(
                    "housing.mortgage",
                    "transport.car_payment",
                    "debt.student_loan",
                    "debt.personal_loan",
                    "debt.interest_fees");

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal FORTY = new BigDecimal("40");

    /**
     * @param debtToIncomePercent total debt ÷ income before tax, as a percent
     * @param paymentToIncomePercent yearly debt payments ÷ income, as a percent; null with under 3
     *     months of history
     * @param over40 whether payments are more than 40% of income; null when the percent is
     */
    record Ratios(
            BigDecimal debtToIncomePercent, BigDecimal paymentToIncomePercent, Boolean over40) {}

    private PeerRatios() {}

    /**
     * The ratios, rounded half-even to 2 places, or empty when the income is unknown or not above
     * zero (the rows stay hidden; nothing divides by zero). {@code Optional} is Java's explicit
     * "maybe a value", like returning {@code undefined} but checked by the compiler.
     */
    static Optional<Ratios> of(
            BigDecimal totalDebt, BigDecimal annualDebtPayments, BigDecimal grossIncome) {
        if (grossIncome == null || grossIncome.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal dti = percent(totalDebt, grossIncome);
        BigDecimal pti =
                annualDebtPayments == null ? null : percent(annualDebtPayments, grossIncome);
        Boolean over40 = pti == null ? null : pti.compareTo(FORTY) > 0;
        return Optional.of(new Ratios(dti, pti, over40));
    }

    /**
     * Yearly debt payments: money out in {@link #DEBT_PAYMENT_CATEGORIES} over the window × 12 /
     * months, half-even to cents, never below zero. Null for an empty window (under 3 months).
     */
    static BigDecimal annualPayments(
            Map<YearMonth, List<MonthTotal>> totals, List<YearMonth> window) {
        if (window.isEmpty()) {
            return null;
        }
        BigDecimal out = BigDecimal.ZERO;
        for (YearMonth m : window) {
            for (MonthTotal total : totals.getOrDefault(m, List.of())) {
                if (DEBT_PAYMENT_CATEGORIES.contains(total.categoryKey())) {
                    out = out.add(total.amount().negate());
                }
            }
        }
        if (out.signum() < 0) {
            out = BigDecimal.ZERO;
        }
        return out.multiply(BigDecimal.valueOf(12))
                .divide(BigDecimal.valueOf(window.size()), 2, RoundingMode.HALF_EVEN);
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal income) {
        return part.multiply(HUNDRED).divide(income, 2, RoundingMode.HALF_EVEN);
    }
}
