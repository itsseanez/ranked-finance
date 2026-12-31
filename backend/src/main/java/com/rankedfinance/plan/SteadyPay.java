package com.rankedfinance.plan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

/**
 * The pay a plan can count on: fixed pay as it is, variable pay at its slower paydays, and only the
 * paydays every month has. Pure.
 */
public final class SteadyPay {

    private static final BigDecimal FOUR = BigDecimal.valueOf(4);
    private static final BigDecimal LEAST_SHIFT = BigDecimal.ONE.setScale(2);

    private SteadyPay() {}

    /** What one extra shift pays; {@code estimated} when it was worked out from the planned pay. */
    public record ShiftPay(BigDecimal amount, boolean estimated) {}

    public static BigDecimal monthlyAmount(IncomeSource source) {
        return source.plannedAmount()
                .multiply(BigDecimal.valueOf(source.schedule().steadyPeriodsPerMonth()))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** What the active sources bring in a month together; 0.00 with none. */
    public static BigDecimal totalMonthly(List<IncomeSource> sources) {
        return sources.stream()
                .filter(IncomeSource::active)
                .map(SteadyPay::monthlyAmount)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    /**
     * The lower quartile of the paydays: a quarter of the way along them in order of size, between
     * two neighbors when it falls between them. {@code amounts} must not be empty.
     */
    public static BigDecimal variableSteadyAmount(List<BigDecimal> amounts) {
        List<BigDecimal> sorted = sorted(amounts);
        int quarters = sorted.size() - 1;
        BigDecimal below = sorted.get(quarters / 4);
        BigDecimal above = sorted.get(Math.min(quarters / 4 + 1, quarters));
        return below.add(
                        above.subtract(below)
                                .multiply(BigDecimal.valueOf(quarters % 4))
                                .divide(FOUR))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** The median of the paydays. {@code amounts} must not be empty. */
    public static BigDecimal fixedSteadyAmount(List<BigDecimal> amounts) {
        List<BigDecimal> sorted = sorted(amounts);
        BigDecimal lower = sorted.get((sorted.size() - 1) / 2);
        BigDecimal upper = sorted.get(sorted.size() / 2);
        return lower.add(upper).divide(BigDecimal.TWO, 2, RoundingMode.HALF_UP);
    }

    /**
     * What one extra shift at this source pays: the amount entered, or else a careful estimate from
     * the planned pay (a payday's pay over the most working days it can cover, in whole dollars).
     * Empty when the source has no shifts to pick up.
     */
    public static Optional<ShiftPay> effectiveShiftPay(IncomeSource source) {
        if (!source.type().allowsExtraWork()) {
            return Optional.empty();
        }
        if (source.extraShiftAmount() != null) {
            return Optional.of(new ShiftPay(source.extraShiftAmount(), false));
        }
        if (!source.type().supportsExtraWork()) {
            return Optional.empty();
        }
        int days =
                switch (source.schedule()) {
                    case WEEKLY -> 5;
                    case BIWEEKLY -> 10;
                    case SEMIMONTHLY -> 11;
                    case MONTHLY, IRREGULAR -> 22;
                };
        BigDecimal estimate =
                source.plannedAmount()
                        .divide(BigDecimal.valueOf(days), 0, RoundingMode.HALF_UP)
                        .setScale(2);
        return Optional.of(new ShiftPay(estimate.max(LEAST_SHIFT), true));
    }

    private static List<BigDecimal> sorted(List<BigDecimal> amounts) {
        if (amounts.isEmpty()) {
            throw new IllegalArgumentException("Needs at least one amount");
        }
        return amounts.stream().sorted().toList();
    }
}
