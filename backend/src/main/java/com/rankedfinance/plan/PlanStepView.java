package com.rankedfinance.plan;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One step on the Plan page. Money crosses as decimal strings.
 *
 * @param kind {@code rank} or {@code goal}
 * @param number its place among the unfinished steps of the route, from 1; 0 for a done step and
 *     for a reached rank's steps
 * @param rank the rank it unlocks, as a key; null for a goal
 * @param action see {@link PlanStep#action()}
 * @param current for a debt its balance; otherwise the amount so far; null when unknown
 * @param target for a debt 0; otherwise the amount to reach; null when it can't be worked out
 * @param percent {@code floor(100 × current ÷ target)}, 0 to 100, for emergency-fund, cover, goal,
 *     and livable steps; null for debts and when either amount is unknown
 * @param status {@code now} (the first unfinished step), {@code next} (the second), {@code later},
 *     {@code done}, or {@code not_started} (a goal with no linked account and nothing in it)
 * @param recoveryRank with a recovery tag, the rank it keeps or earns back, as a key; it can be
 *     above {@code rank}; null otherwise
 * @param projection {@code reached}, {@code projected}, {@code no_pace}, or {@code unknown}
 * @param projectedOn set only for {@code projected}
 * @param targetDate a goal's target date, or null
 * @param reachable false when the projected date is after the target date, or at no pace
 * @param monthlyAmount what the step gets in its first month as the current step; null when none
 * @param investedShareLastMonth for {@code invest_share}, money invested over income in Platinum's
 *     last window, to four places (rounded down); null otherwise or with no income
 * @param name a goal's name; null for a rank step
 * @param goalAfterRank the gap a goal is stored in, as a rank key (null = before every rank); it
 *     can differ from its section's {@code afterRank}, since reached ranks' gaps merge into the
 *     first one; null for a rank step
 */
public record PlanStepView(
        String id,
        String kind,
        int number,
        String rank,
        String action,
        int partIndex,
        int partCount,
        UUID accountId,
        String accountName,
        String institutionName,
        String current,
        String target,
        Integer percent,
        String apr,
        String lockedReason,
        String hint,
        UUID hintAccountId,
        String status,
        String recovery,
        Integer daysLeft,
        String recoveryRank,
        String route,
        String projection,
        LocalDate projectedOn,
        LocalDate targetDate,
        boolean reachable,
        String monthlyAmount,
        String investedShareLastMonth,
        String name,
        String goalAfterRank) {}
