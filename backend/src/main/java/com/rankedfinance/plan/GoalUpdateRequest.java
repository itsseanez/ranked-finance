package com.rankedfinance.plan;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Change a goal. A null field leaves the value unchanged; clearAccount, clearTargetDate, and
 * clearEventPreset unset those three fields instead.
 *
 * @param monthlyCostChange as in {@link GoalRequest}; 0 removes it
 * @param retireCostChange true marks the cost change done today, false takes that mark back. Left
 *     null, moving the event to a later day than today takes it back too.
 */
public record GoalUpdateRequest(
        String name,
        String targetAmount,
        LocalDate targetDate,
        UUID accountId,
        String afterRank,
        Boolean clearAccount,
        Boolean clearTargetDate,
        String eventPreset,
        Boolean clearEventPreset,
        String monthlyCostChange,
        Boolean retireCostChange) {}
