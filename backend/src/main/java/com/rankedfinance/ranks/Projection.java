package com.rankedfinance.ranks;

import java.time.LocalDate;

/**
 * When a rank would be reached at the current pace, after stacking. {@code projectedOn} is set only
 * for {@link ProjectionOutcome#PROJECTED} and is null otherwise. An estimate only: it never affects
 * a rank's outcome.
 */
public record Projection(ProjectionOutcome outcome, LocalDate projectedOn) {}
