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
import org.junit.jupiter.api.Test;

/** Debt-to-income and debt payments to income (spec, Debt-to-income with income before tax). */
class PeerRatiosTest {

    private static final YearMonth LAST = YearMonth.of(2026, 11);

    private final Map<YearMonth, List<MonthTotal>> totals = new HashMap<>();

    private void spend(YearMonth month, String key, String amount) {
        totals.computeIfAbsent(month, m -> new ArrayList<>())
                .add(new MonthTotal(key, CategoryKind.SPENDING, new BigDecimal(amount)));
    }

    private static List<YearMonth> months(int count) {
        return PeerMonths.window(LAST.minusMonths(count), LAST);
    }

    private static BigDecimal money(String v) {
        return new BigDecimal(v);
    }

    @Test
    void debtToIncomePercent() {
        PeerRatios.Ratios r =
                PeerRatios.of(money("20000.00"), null, money("80000.00")).orElseThrow();

        assertThat(r.debtToIncomePercent()).isEqualTo(money("25.00"));
        assertThat(r.paymentToIncomePercent()).isNull();
        assertThat(r.over40()).isNull();
    }

    @Test
    void percentsRoundHalfEven() {
        // 1 / 3 of income: 33.333... → 33.33
        PeerRatios.Ratios r =
                PeerRatios.of(money("10000.00"), money("10000.00"), money("30000.00"))
                        .orElseThrow();

        assertThat(r.debtToIncomePercent()).isEqualTo(money("33.33"));
        assertThat(r.paymentToIncomePercent()).isEqualTo(money("33.33"));
    }

    @Test
    void zeroIncomeHidesRatios() {
        assertThat(PeerRatios.of(money("20000.00"), money("6000.00"), money("0.00"))).isEmpty();
    }

    @Test
    void nullIncomeHidesRatios() {
        assertThat(PeerRatios.of(money("20000.00"), money("6000.00"), null)).isEmpty();
    }

    @Test
    void paymentsAnnualizedFromSixMonths() {
        for (YearMonth m : months(6)) {
            spend(m, "transport.car_payment", "-400.00");
            spend(m, "debt.interest_fees", "-200.00");
            spend(m, "food.groceries", "-900.00");
        }

        assertThat(PeerRatios.annualPayments(totals, months(6))).isEqualTo(money("7200.00"));
    }

    @Test
    void paymentsReadOnlyTheWindow() {
        for (YearMonth m : months(12)) {
            spend(m, "housing.mortgage", "-1000.00");
        }
        spend(LAST.minusMonths(12), "housing.mortgage", "-50000.00");
        spend(LAST.plusMonths(1), "housing.mortgage", "-50000.00");

        assertThat(PeerRatios.annualPayments(totals, months(12))).isEqualTo(money("12000.00"));
    }

    @Test
    void noWindowHasNoPayments() {
        spend(LAST, "debt.student_loan", "-300.00");

        assertThat(PeerRatios.annualPayments(totals, List.of())).isNull();
    }

    @Test
    void over40Flag() {
        PeerRatios.Ratios exactly40 =
                PeerRatios.of(money("0.00"), money("32000.00"), money("80000.00")).orElseThrow();
        PeerRatios.Ratios over =
                PeerRatios.of(money("0.00"), money("32008.00"), money("80000.00")).orElseThrow();

        assertThat(exactly40.paymentToIncomePercent()).isEqualTo(money("40.00"));
        assertThat(exactly40.over40()).isFalse();
        assertThat(over.paymentToIncomePercent()).isEqualTo(money("40.01"));
        assertThat(over.over40()).isTrue();
    }
}
