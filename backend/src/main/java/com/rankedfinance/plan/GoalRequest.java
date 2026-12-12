package com.rankedfinance.plan;

import java.time.LocalDate;
import java.util.UUID;

/** Create a goal. name and targetAmount are required; afterRank null puts it before every rank. */
public record GoalRequest(
        String name, String targetAmount, LocalDate targetDate, UUID accountId, String afterRank) {}
