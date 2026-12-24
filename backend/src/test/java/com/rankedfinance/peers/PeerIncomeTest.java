package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The household's yearly income for the CPS card (spec, Income and dollars): every Income-category
 * deposit into shared accounts over the last 12 complete months, annualized from 3 to 11 months.
 */
class PeerIncomeTest {

    private static final YearMonth LAST_COMPLETE = YearMonth.of(2026, 10);

    private final Map<YearMonth, List<MonthTotal>> totals = new HashMap<>();

    private void income(YearMonth month, String key, String amount) {
        add(month, key, CategoryKind.INCOME, amount);
    }

    private void add(YearMonth month, String key, CategoryKind kind, String amount) {
        totals.computeIfAbsent(month, m -> new ArrayList<>())
                .add(new MonthTotal(key, kind, new BigDecimal(amount)));
    }

    /** {@code amount} of paycheck in every month from {@code from} through {@code to}. */
    private void paychecks(YearMonth from, YearMonth to, String amount) {
        for (YearMonth m = from; !m.isAfter(to); m = m.plusMonths(1)) {
            income(m, "income.paycheck", amount);
        }
    }

    private Optional<PeerIncome.AnnualIncome> annual(YearMonth firstDataMonth) {
        return PeerIncome.annual(totals, firstDataMonth, LAST_COMPLETE);
    }

    @Test
    void incomeNeedsThreeCompleteMonths() {
        paychecks(YearMonth.of(2026, 8), LAST_COMPLETE, "5000.00");

        // August is the first month of data, so only September and October are complete.
        assertThat(annual(YearMonth.of(2026, 8))).isEmpty();
        assertThat(annual(YearMonth.of(2026, 7)))
                .contains(new PeerIncome.AnnualIncome(new BigDecimal("60000.00"), 3));
        // Data that starts this month or last leaves nothing complete.
        assertThat(annual(LAST_COMPLETE)).isEmpty();
        assertThat(annual(LAST_COMPLETE.plusMonths(1))).isEmpty();
    }

    @Test
    void partialFirstMonthExcluded() {
        income(YearMonth.of(2026, 4), "income.paycheck", "9999.00");
        paychecks(YearMonth.of(2026, 5), LAST_COMPLETE, "5000.00");

        assertThat(annual(YearMonth.of(2026, 4)))
                .contains(new PeerIncome.AnnualIncome(new BigDecimal("60000.00"), 6));
    }

    @Test
    void annualizesUnderTwelve() {
        paychecks(YearMonth.of(2026, 5), LAST_COMPLETE, "5000.00");
        assertThat(annual(YearMonth.of(2026, 4)))
                .contains(new PeerIncome.AnnualIncome(new BigDecimal("60000.00"), 6));

        // 1,000.00 over 7 months is 1,714.2857... a year, rounded half-even to cents.
        totals.clear();
        income(YearMonth.of(2026, 10), "income.other", "1000.00");
        assertThat(annual(YearMonth.of(2026, 3)))
                .contains(new PeerIncome.AnnualIncome(new BigDecimal("1714.29"), 7));
    }

    @Test
    void capsAtTwelve() {
        // Two years of data: only November 2025 through October 2026 count.
        paychecks(YearMonth.of(2024, 11), LAST_COMPLETE, "5000.00");
        income(YearMonth.of(2025, 10), "income.other", "100000.00");

        assertThat(annual(YearMonth.of(2024, 10)))
                .contains(new PeerIncome.AnnualIncome(new BigDecimal("60000.00"), 12));
        // Exactly 12 complete months is the same.
        assertThat(annual(YearMonth.of(2025, 10)))
                .contains(new PeerIncome.AnnualIncome(new BigDecimal("60000.00"), 12));
    }

    @Test
    void gapMonthCountsAsZero() {
        // April through October is 7 complete months; July has no rows.
        paychecks(YearMonth.of(2026, 4), YearMonth.of(2026, 6), "7000.00");
        paychecks(YearMonth.of(2026, 8), LAST_COMPLETE, "7000.00");

        assertThat(annual(YearMonth.of(2026, 3)))
                .contains(new PeerIncome.AnnualIncome(new BigDecimal("72000.00"), 7));
    }

    @Test
    void includesInterestDividendsAndRefunds() {
        income(YearMonth.of(2026, 8), "income.paycheck", "4000.00");
        income(YearMonth.of(2026, 8), "income.interest", "10.00");
        income(YearMonth.of(2026, 9), "income.paycheck", "4000.00");
        income(YearMonth.of(2026, 9), "income.dividends", "20.00");
        income(YearMonth.of(2026, 10), "income.paycheck", "4000.00");
        income(YearMonth.of(2026, 10), "income.tax_refund", "1500.00");
        // Spending (refunds included) and transfers are never income.
        add(YearMonth.of(2026, 9), "food.groceries", CategoryKind.SPENDING, "-800.00");
        add(YearMonth.of(2026, 9), "food.restaurants", CategoryKind.SPENDING, "35.00");
        add(YearMonth.of(2026, 10), "transfer.savings", CategoryKind.TRANSFER, "3000.00");

        // 13,530.00 over 3 months is 54,120.00 a year.
        assertThat(annual(YearMonth.of(2026, 7)))
                .contains(new PeerIncome.AnnualIncome(new BigDecimal("54120.00"), 3));
    }
}
