package com.rankedfinance.plan;

/**
 * Pay above the steady amount and the days it could save. Money crosses as decimal strings.
 *
 * @param period {@code current_month}, or {@code last_month} until this month passes steady pay
 * @param steadyMonthly the steady pay the plan counts on
 * @param earnedIncome what came in that month
 * @param extraAmount how much of it was above steady pay
 * @param stepId the route's first unfinished step, one of {@code route}'s ids; null when there is
 *     none
 * @param stepDaysCloser the days all of the extra would bring that step closer, 0 or more; null
 *     when the step has no date to bring closer
 * @param rank the next rank, as a key; null when every rank is met
 * @param rankDaysCloser the same for the next rank
 */
public record ExtraPayView(
        String period,
        String steadyMonthly,
        String earnedIncome,
        String extraAmount,
        String stepId,
        Integer stepDaysCloser,
        String rank,
        Integer rankDaysCloser) {}
