package com.rankedfinance.ranks;

import java.time.LocalDate;

/**
 * When a rank would be reached at the current pace, after stacking. {@code projectedOn} is set only
 * for {@link ProjectionOutcome#PROJECTED} and is null otherwise. An estimate only: it never affects
 * a rank's outcome.
 */
public record Projection(ProjectionOutcome outcome, LocalDate projectedOn, Rank unlocksWith) {

    /**
     * A projection for a rank working toward its own number, or already held: it names no other
     * rank. {@code unlocksWith} is set only for a rank whose own rule is met that you'll hold once
     * the named lower rank is earned ("Unlocks with Platinum").
     */
    public Projection(ProjectionOutcome outcome, LocalDate projectedOn) {
        this(outcome, projectedOn, null);
    }
}
