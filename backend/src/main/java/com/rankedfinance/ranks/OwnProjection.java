package com.rankedfinance.ranks;

import java.util.OptionalInt;

/**
 * One rank's own estimate before stacking, in whole months from today. {@code months} is present
 * only for {@link ProjectionOutcome#PROJECTED}. {@link RankProjection#stack} turns these into dated
 * {@link Projection}s.
 *
 * <p>{@code OptionalInt} is Java's "an int or nothing" box, like {@code number | undefined} in
 * TypeScript but without boxing to an object {@code Integer}.
 */
public record OwnProjection(ProjectionOutcome outcome, OptionalInt months) {

    public OwnProjection {
        if ((outcome == ProjectionOutcome.PROJECTED) != months.isPresent()) {
            throw new IllegalArgumentException("months must be present only for PROJECTED");
        }
    }

    public static OwnProjection reached() {
        return new OwnProjection(ProjectionOutcome.REACHED, OptionalInt.empty());
    }

    public static OwnProjection inMonths(int months) {
        if (months < 0) {
            throw new IllegalArgumentException("months must be zero or more");
        }
        return new OwnProjection(ProjectionOutcome.PROJECTED, OptionalInt.of(months));
    }

    public static OwnProjection noPace() {
        return new OwnProjection(ProjectionOutcome.NO_PACE, OptionalInt.empty());
    }

    public static OwnProjection unknown() {
        return new OwnProjection(ProjectionOutcome.UNKNOWN, OptionalInt.empty());
    }

    /**
     * From a month count such as {@link RankProjection#monthsAtPace}'s: present means projected,
     * empty means no pace.
     */
    public static OwnProjection fromMonths(OptionalInt months) {
        return months.isPresent() ? inMonths(months.getAsInt()) : noPace();
    }
}
