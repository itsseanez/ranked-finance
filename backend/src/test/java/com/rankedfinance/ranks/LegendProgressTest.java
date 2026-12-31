package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class LegendProgressTest {

    private static final LocalDate DAY = LocalDate.of(2026, 1, 1);

    private static LegendProgress progress(String assets, String monthlySpending) {
        return LegendProgress.of(
                DAY,
                assets == null ? null : new BigDecimal(assets),
                Optional.ofNullable(monthlySpending).map(BigDecimal::new),
                25);
    }

    @Test
    void yearsCoveredIsAssetsOverTwelveMonthsOfSpending() {
        LegendProgress p = progress("150000.00", "4000.00");

        assertThat(p.date()).isEqualTo(DAY);
        assertThat(p.assets()).isEqualTo(new BigDecimal("150000.00"));
        assertThat(p.yearlySpending()).isEqualTo(new BigDecimal("48000.00"));
        assertThat(p.yearsCovered()).isEqualTo(new BigDecimal("3.1")); // 3.125
        assertThat(p.targetYears()).isEqualTo(25);
    }

    @Test
    void yearsRoundHalfUpToOneDecimal() {
        // 1,000 a month is 12,000 a year; 3,000 covers exactly 0.25 years.
        assertThat(progress("3000.00", "1000.00").yearsCovered()).isEqualTo("0.3");
        assertThat(progress("2999.99", "1000.00").yearsCovered()).isEqualTo("0.2");
    }

    @Test
    void zeroAssetsCoverNoYearsAndNegativeAssetsCountBelowZero() {
        assertThat(progress("0.00", "1000.00").yearsCovered()).isEqualByComparingTo("0");
        // A rental worth less than its loan can take the total below zero.
        assertThat(progress("-6000.00", "1000.00").yearsCovered()).isEqualTo("-0.5");
    }

    @Test
    void noSpendingLeavesTheYearsUnknown() {
        for (String spending : new String[] {"0.00", "-5.00"}) {
            LegendProgress p = progress("5000.00", spending);
            assertThat(p.assets()).isEqualByComparingTo("5000.00");
            assertThat(p.yearlySpending()).isNull();
            assertThat(p.yearsCovered()).isNull();
        }
    }

    @Test
    void tooLittleSpendingHistoryKeepsTheAssets() {
        LegendProgress p = progress("5000.00", null);

        assertThat(p.assets()).isEqualByComparingTo("5000.00");
        assertThat(p.yearlySpending()).isNull();
        assertThat(p.yearsCovered()).isNull();
        assertThat(p.targetYears()).isEqualTo(25);
    }

    @Test
    void aDayWithNoCountedAccountsIsUnknownNotZero() {
        LegendProgress p = progress(null, "1000.00");

        assertThat(p.assets()).isNull();
        assertThat(p.yearlySpending()).isNull();
        assertThat(p.yearsCovered()).isNull();
    }
}
