package com.rankedfinance.ranks;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Estimates when each unreached rank would be reached at the current pace. Pure: data and the date
 * go in, a result comes out. These are estimates for display only and never change a rank's
 * outcome.
 */
public final class RankProjection {

    /** Fifty years: anything further out is "not at your current pace". */
    static final int MAX_MONTHS = 600;

    private static final BigDecimal TWELFTH =
            BigDecimal.ONE.divide(BigDecimal.valueOf(12), MathContext.DECIMAL64);

    private RankProjection() {}

    /**
     * Months until {@code value} reaches {@code target} at a steady monthly pace, rounded up. Zero
     * when already at or above the target. For a debt falling to 0, pass value = -debt, target = 0,
     * and the monthly paydown as a positive "toward" pace. Empty when the pace is zero or negative,
     * or the target is beyond 600 months.
     */
    public static OptionalInt monthsAtPace(
            BigDecimal value, BigDecimal target, BigDecimal pacePerMonth) {
        BigDecimal gap = target.subtract(value);
        if (gap.signum() <= 0) {
            return OptionalInt.of(0);
        }
        if (pacePerMonth.signum() <= 0) {
            return OptionalInt.empty();
        }
        BigDecimal months = gap.divide(pacePerMonth, 0, RoundingMode.CEILING);
        if (months.compareTo(BigDecimal.valueOf(MAX_MONTHS)) > 0) {
            return OptionalInt.empty();
        }
        return OptionalInt.of(months.intValueExact());
    }

    /**
     * Months for Diamond through Legend. Each month the invested part grows at {@code annualGrowth}
     * (compounded monthly), then both parts get their monthly additions; the other part (cash,
     * rental equity) does not grow. Zero when already at the target. Empty when not reachable
     * within 600 months.
     */
    public static OptionalInt monthsWithGrowth(
            BigDecimal invested,
            BigDecimal other,
            BigDecimal investedAdditions,
            BigDecimal otherAdditions,
            BigDecimal annualGrowth,
            BigDecimal target) {
        BigDecimal growthFactor = BigDecimal.ONE.add(monthlyRate(annualGrowth));
        BigDecimal inv = invested;
        BigDecimal oth = other;
        for (int month = 0; month <= MAX_MONTHS; month++) {
            if (inv.add(oth).compareTo(target) >= 0) {
                return OptionalInt.of(month);
            }
            inv = inv.multiply(growthFactor, MathContext.DECIMAL64).add(investedAdditions);
            oth = oth.add(otherAdditions);
        }
        return OptionalInt.empty();
    }

    /**
     * The monthly rate {@code (1 + g)^(1/12) - 1}. BigDecimal has no fractional power, so this uses
     * {@code Math.pow} on a double and rounds back to 10 decimal places. That is fine here because
     * it is a growth assumption for an estimated date, not money math on real balances.
     */
    static BigDecimal monthlyRate(BigDecimal annualGrowth) {
        double rate = Math.pow(1 + annualGrowth.doubleValue(), TWELFTH.doubleValue()) - 1;
        return BigDecimal.valueOf(rate).setScale(10, RoundingMode.HALF_EVEN);
    }

    /**
     * Applies stacking up the ladder and turns months into dates from {@code today}.
     *
     * <ul>
     *   <li>A rank is REACHED only when it is held: its own estimate is REACHED and so is every
     *       rank below it. A held rank holds nothing back.
     *   <li>Any other rank looks at itself and every unreached rank below it: any NO_PACE gives
     *       NO_PACE; otherwise any UNKNOWN gives UNKNOWN; otherwise PROJECTED on the latest of
     *       their dates. A rank whose own rule is already met but sits above an unreached one adds
     *       zero months of its own, so it takes the outcome below it: the date means when you'd
     *       hold it.
     *   <li>A date is {@code today.plusMonths(n)}: the same day of the month, or the month's last
     *       day when it is shorter.
     *   <li>A rank missing from {@code own} counts as UNKNOWN.
     * </ul>
     *
     * Returns an entry for every rank.
     */
    public static Map<Rank, Projection> stack(Map<Rank, OwnProjection> own, LocalDate today) {
        // EnumMap is a Map keyed by an enum that iterates in the enum's declared (ladder) order.
        Map<Rank, Projection> result = new EnumMap<>(Rank.class);
        boolean noPaceBelow = false;
        boolean unknownBelow = false;
        LocalDate latestBelow = null;
        boolean heldBelow = true;
        // The highest rank so far still working on its own number: the one an own-met rank above
        // it waits for.
        Rank lastUnmet = null;
        for (Rank rank : Rank.values()) {
            OwnProjection mine = own.getOrDefault(rank, OwnProjection.unknown());
            switch (mine.outcome()) {
                case REACHED -> {
                    if (heldBelow) {
                        result.put(rank, new Projection(ProjectionOutcome.REACHED, null));
                        continue;
                    }
                    // Met on its own, but not held: it waits for the ranks below.
                    result.put(rank, stacked(noPaceBelow, unknownBelow, latestBelow, lastUnmet));
                    continue;
                }
                case NO_PACE -> noPaceBelow = true;
                case UNKNOWN -> unknownBelow = true;
                case PROJECTED -> {
                    LocalDate date = today.plusMonths(mine.months().getAsInt());
                    if (latestBelow == null || date.isAfter(latestBelow)) {
                        latestBelow = date;
                    }
                }
            }
            heldBelow = false;
            lastUnmet = rank;
            result.put(rank, stacked(noPaceBelow, unknownBelow, latestBelow, null));
        }
        return result;
    }

    private static Projection stacked(
            boolean noPaceBelow, boolean unknownBelow, LocalDate latestBelow, Rank unlocksWith) {
        if (noPaceBelow) {
            return new Projection(ProjectionOutcome.NO_PACE, null, unlocksWith);
        }
        if (unknownBelow) {
            return new Projection(ProjectionOutcome.UNKNOWN, null, unlocksWith);
        }
        return new Projection(ProjectionOutcome.PROJECTED, latestBelow, unlocksWith);
    }
}
