package com.rankedfinance.ranks;

import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Which months count as "monthly spending" for the rank rules, and the median of them. Pure. */
public final class SpendingMonths {

    /** Payments on debt: left out of Legend's number. The mortgage stays in. */
    public static final Set<String> DEBT_PAYMENT_KEYS =
            Set.of(
                    "transport.car_payment",
                    "debt.student_loan",
                    "debt.personal_loan",
                    "debt.interest_fees");

    private SpendingMonths() {}

    /**
     * The newest {@code max} complete months before {@code current}, newest first, that the data
     * covers in full: the earliest transaction is on or before the month's first day. Empty when
     * there are no transactions.
     */
    public static List<YearMonth> eligible(
            YearMonth current, LocalDate earliestTransaction, int max) {
        List<YearMonth> months = new ArrayList<>();
        if (earliestTransaction == null) {
            return months;
        }
        for (YearMonth m = current.minusMonths(1); months.size() < max; m = m.minusMonths(1)) {
            if (earliestTransaction.isAfter(m.atDay(1))) {
                break;
            }
            months.add(m);
        }
        return months;
    }

    /**
     * Empty with fewer than {@code minMonths} months (or none); for an even count the mean of the
     * middle two.
     */
    public static Optional<BigDecimal> median(List<BigDecimal> monthly, int minMonths) {
        if (monthly.isEmpty() || monthly.size() < minMonths) {
            return Optional.empty();
        }
        List<BigDecimal> sorted = monthly.stream().sorted().toList();
        int n = sorted.size();
        BigDecimal result =
                n % 2 == 1
                        ? sorted.get(n / 2)
                        : sorted.get(n / 2 - 1)
                                .add(sorted.get(n / 2))
                                .divide(BigDecimal.TWO, 2, RoundingMode.HALF_UP);
        return Optional.of(result.setScale(2, RoundingMode.HALF_UP));
    }

    /** Money out of spending categories as a positive number, refunds netted, never below zero. */
    public static BigDecimal spending(List<MonthTotal> month, Set<String> withoutKeys) {
        BigDecimal out =
                month.stream()
                        .filter(t -> t.kind() == com.rankedfinance.categories.CategoryKind.SPENDING)
                        .filter(t -> !withoutKeys.contains(t.categoryKey()))
                        .map(MonthTotal::amount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .negate();
        return out.signum() < 0
                ? BigDecimal.ZERO.setScale(2)
                : out.setScale(2, RoundingMode.HALF_UP);
    }
}
