package com.rankedfinance.plan;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Create a goal, which can be a life event. name and targetAmount are required; afterRank null puts
 * it before every rank.
 *
 * @param targetAmount 0 or more; 0 only with a monthlyCostChange, and then with no accountId
 * @param eventPreset a {@link LifeEventPreset} key, or null
 * @param monthlyCostChange what the event adds to a month's spending from its date on, below 0 when
 *     a cost ends; null means none. It needs a targetDate.
 */
public record GoalRequest(
        String name,
        String targetAmount,
        LocalDate targetDate,
        UUID accountId,
        String afterRank,
        String eventPreset,
        String monthlyCostChange) {}
