package com.rankedfinance.plan;

/** Move a goal into a gap (afterRank null is before every rank) at a 0-based index. */
public record GoalMoveRequest(String afterRank, int index) {}
