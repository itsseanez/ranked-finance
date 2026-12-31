package com.rankedfinance.ranks;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Optional;

/**
 * How close the household was to Legend on one day: how many years of its spending its savings
 * would cover, out of the years Legend asks for.
 *
 * @param assets what Legend counted that day ({@link LegendAssets}); null when no counted account
 *     had a balance that day, so a day before tracking began is unknown rather than zero
 * @param yearlySpending twelve times the monthly average without debt payments; null while that
 *     average is unknown or not above zero, or when {@code assets} is null
 * @param yearsCovered {@code assets / yearlySpending} to one decimal; null with no yearly spending
 * @param targetYears the years of spending Legend asks for, from {@code rank_definitions}
 */
public record LegendProgress(
        LocalDate date,
        BigDecimal assets,
        BigDecimal yearlySpending,
        BigDecimal yearsCovered,
        int targetYears) {

    private static final BigDecimal MONTHS_IN_A_YEAR = BigDecimal.valueOf(12);

    public static LegendProgress of(
            LocalDate date,
            BigDecimal assets,
            Optional<BigDecimal> monthlySpendingWithoutDebtPayments,
            int targetYears) {
        BigDecimal yearlySpending =
                assets == null
                        ? null
                        : monthlySpendingWithoutDebtPayments
                                .filter(monthly -> monthly.signum() > 0)
                                .map(monthly -> monthly.multiply(MONTHS_IN_A_YEAR))
                                .orElse(null);
        BigDecimal yearsCovered =
                yearlySpending == null
                        ? null
                        : assets.divide(yearlySpending, 1, RoundingMode.HALF_UP);
        return new LegendProgress(date, assets, yearlySpending, yearsCovered, targetYears);
    }
}
