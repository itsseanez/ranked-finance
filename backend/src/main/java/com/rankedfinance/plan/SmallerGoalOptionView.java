package com.rankedfinance.plan;

import java.time.LocalDate;

/** What the goal holds by its target date, in whole dollars. */
public record SmallerGoalOptionView(String reachableAmount, LocalDate targetDate) {}
