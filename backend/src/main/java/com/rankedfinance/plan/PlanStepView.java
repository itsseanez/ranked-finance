package com.rankedfinance.plan;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One step on the Plan page. Money crosses as decimal strings.
 *
 * @param kind {@code rank}, {@code goal}, or {@code cash_flow}
 * @param number its place among the unfinished steps of the route, from 1; 0 for a done step, for a
 *     reached rank's steps, and for a life event with nothing to save for (target 0.00), which is
 *     {@code later} until its cost change retires
 * @param rank the rank it unlocks, as a key; null for a goal and for {@code cash_flow}
 * @param action see {@link PlanStep#action()}
 * @param current for a debt its balance; for {@code cash_flow} the average spending; otherwise the
 *     amount so far; null when unknown
 * @param target for a debt 0; for {@code cash_flow} the average income to get under; otherwise the
 *     amount to reach; null when it can't be worked out
 * @param percent {@code floor(100 × current ÷ target)}, 0 to 100, for emergency-fund, cover, goal,
 *     and livable steps; null for debts and when either amount is unknown
 * @param status {@code now} (the first unfinished step), {@code next} (the second), {@code later},
 *     {@code done}, {@code not_started} (a goal with no linked account and nothing in it), or
 *     {@code waiting} (any unfinished step after a {@code cash_flow} one)
 * @param recoveryRank with a recovery tag, the rank it keeps or earns back, as a key; it can be
 *     above {@code rank}; null otherwise
 * @param projection {@code reached}, {@code projected}, {@code no_pace}, {@code unknown}, or {@code
 *     waiting} (with that status)
 * @param projectedOn set only for {@code projected}
 * @param targetDate a goal's target date, or null
 * @param reachable false when the projected date is after the target date, or at no pace; true
 *     while waiting
 * @param name a goal's name; null for a rank step
 * @param goalAfterRank the gap a goal is stored in, as a rank key (null = before every rank); it
 *     can differ from its section's {@code afterRank}, since reached ranks' gaps merge into the
 *     first one; null for a rank step
 * @param spendingGuard only for {@code cash_flow}: the gap and where the money goes
 * @param options for a goal that isn't reachable, what would make it work; null when nothing would
 *     and for every other step
 * @param eventPreset a goal's {@link LifeEventPreset} key, or null
 * @param monthlyCostChange what a life event adds to a month's spending from {@code targetDate} on,
 *     below 0 when a cost ends; null for none
 * @param costChangeState {@code upcoming} before that date, {@code active} from it on, {@code
 *     retired} once the plan no longer counts it; null without a cost change
 * @param costChangeRetiredOn the day someone marked the cost change done; null when no one did,
 *     even once it has retired by itself
 * @param costChangeAutoRetiresOn the day it retires by itself; null without a cost change
 * @param afterEvent only for Gold's emergency fund, while a life event would move its target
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
        String name,
        String goalAfterRank,
        SpendingGuardView spendingGuard,
        GoalOptionsView options,
        String eventPreset,
        String monthlyCostChange,
        String costChangeState,
        LocalDate costChangeRetiredOn,
        LocalDate costChangeAutoRetiresOn,
        AfterEventTargetView afterEvent) {}
