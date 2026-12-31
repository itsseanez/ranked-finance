package com.rankedfinance.plan;

import java.util.List;
import java.util.UUID;

/**
 * What extra shifts would do to the plan's dates. Money crosses as decimal strings.
 *
 * @param estimated true when {@code shiftPay} was worked out from the source's planned pay
 * @param stepId the route's first unfinished step, one of {@code route}'s ids; null when there is
 *     none, and then every {@code step} here is null too
 * @param rank the next rank, as a key; null when every rank is met, and then every {@code rank}
 *     date is null too
 * @param scenarios one, two, and three extra shifts a week
 */
public record WorkMoreView(
        UUID sourceId,
        String sourceName,
        String sourceType,
        String shiftPay,
        boolean estimated,
        String stepId,
        String rank,
        WorkMoreDateView baselineStep,
        WorkMoreDateView baselineRank,
        List<WorkMoreScenarioView> scenarios) {}
