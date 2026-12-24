package com.rankedfinance.peers;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The household's yearly income for the CPS card (spec, Income and dollars). Pure. It matches the
 * survey's definition, not the plan's: every Income-category total counts, interest, dividends, and
 * tax refunds included. The totals are {@code monthly_totals}, which count shared accounts only.
 */
final class PeerIncome {

    static final int WINDOW_MONTHS = 12;
    static final int MIN_MONTHS = 3;

    /**
     * @param amount a year's income, annualized when fewer than 12 months were read
     * @param months the complete months read (3 to 12)
     */
    record AnnualIncome(BigDecimal amount, int months) {}

    private PeerIncome() {}

    /**
     * The last 12 complete months of income. A month counts when it is after {@code firstDataMonth}
     * (the month of the oldest transaction, which is only partly there) and no later than {@code
     * lastComplete}; a month inside that window with no rows is zero. Fewer than 3 months is empty;
     * 3 to 11 are annualized ({@code sum × 12 / months}, half-even to cents).
     */
    static Optional<AnnualIncome> annual(
            Map<YearMonth, List<MonthTotal>> totals,
            YearMonth firstDataMonth,
            YearMonth lastComplete) {
        YearMonth start = lastComplete.minusMonths(WINDOW_MONTHS - 1L);
        if (!firstDataMonth.isBefore(start)) {
            start = firstDataMonth.plusMonths(1);
        }
        int months = 0;
        BigDecimal sum = BigDecimal.ZERO;
        for (YearMonth m = start; !m.isAfter(lastComplete); m = m.plusMonths(1)) {
            months++;
            for (MonthTotal total : totals.getOrDefault(m, List.of())) {
                if (total.kind() == CategoryKind.INCOME) {
                    sum = sum.add(total.amount());
                }
            }
        }
        if (months < MIN_MONTHS) {
            return Optional.empty();
        }
        BigDecimal amount =
                months == WINDOW_MONTHS
                        ? sum.setScale(2, RoundingMode.HALF_EVEN)
                        : sum.multiply(BigDecimal.valueOf(WINDOW_MONTHS))
                                .divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_EVEN);
        return Optional.of(new AnnualIncome(amount, months));
    }
}
