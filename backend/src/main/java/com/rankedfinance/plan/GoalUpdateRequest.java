package com.rankedfinance.plan;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Change a goal. A null field leaves the value unchanged; clearAccount and clearTargetDate unset
 * those two fields instead.
 */
public record GoalUpdateRequest(
        String name,
        String targetAmount,
        LocalDate targetDate,
        UUID accountId,
        String afterRank,
        Boolean clearAccount,
        Boolean clearTargetDate) {}
