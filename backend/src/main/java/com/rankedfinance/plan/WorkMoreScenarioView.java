package com.rankedfinance.plan;

/** The dates with {@code extraShifts} more shifts every week. */
public record WorkMoreScenarioView(
        int extraShifts, String addedMonthly, WorkMoreDateView step, WorkMoreDateView rank) {}
