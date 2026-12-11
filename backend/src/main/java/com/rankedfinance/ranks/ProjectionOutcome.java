package com.rankedfinance.ranks;

/** How an estimated date for a rank turned out. */
public enum ProjectionOutcome {
    /** Met today, so there is no date. */
    REACHED,
    /** Not met yet; the current pace gets there on a date. */
    PROJECTED,
    /** The pace is zero or moving away from the target, or the target is beyond 600 months. */
    NO_PACE,
    /** Too little history, or the target itself is unknown. */
    UNKNOWN
}
