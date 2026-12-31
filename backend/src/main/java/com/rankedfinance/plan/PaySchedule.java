package com.rankedfinance.plan;

import java.util.Locale;

/** How often an income source pays. */
public enum PaySchedule {
    WEEKLY(4),
    BIWEEKLY(2),
    SEMIMONTHLY(2),
    MONTHLY(1),
    IRREGULAR(1);

    private final int steadyPeriodsPerMonth;

    PaySchedule(int steadyPeriodsPerMonth) {
        this.steadyPeriodsPerMonth = steadyPeriodsPerMonth;
    }

    /** The lower-case wire value, such as {@code semimonthly}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The schedule for an exact wire value; throws on anything else, null included. */
    public static PaySchedule of(String key) {
        for (PaySchedule schedule : values()) {
            if (schedule.key().equals(key)) {
                return schedule;
            }
        }
        throw new IllegalArgumentException("Unknown pay schedule");
    }

    /**
     * The paydays every month is sure to have. A month with one more (a third biweekly paycheck, a
     * fifth week) brings extra pay instead of raising what the plan counts on.
     */
    public int steadyPeriodsPerMonth() {
        return steadyPeriodsPerMonth;
    }
}
