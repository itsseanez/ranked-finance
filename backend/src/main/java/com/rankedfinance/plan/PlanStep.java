package com.rankedfinance.plan;

import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * One step of the plan: a rank step generated from today's facts, a personal goal, or "spend less
 * than you bring in".
 *
 * @param id stable: {@code <rank>:<action>}, {@code <rank>:<action>:<accountId>}, a goal's UUID, or
 *     {@code cash_flow:spend_less_than_income}
 * @param rank the rank this step unlocks; null for a goal and for spending less
 * @param action what to do: {@code add_account}, {@code choose_emergency_fund}, {@code
 *     save_emergency_fund}, {@code pay_off_debt}, {@code enter_apr}, {@code build_cover}, {@code
 *     covered}, {@code reach_livable}, {@code goal}, or {@code spend_less_than_income}
 * @param partIndex this step's place among its rank's steps, from 1 ("1 of 2"); 0 without a rank
 * @param partCount how many steps its rank has; 0 without a rank
 * @param current for a debt its balance; for spending less, the average spending; otherwise the
 *     amount so far, or null when unknown
 * @param target for a debt 0; for spending less, the average income to get under; otherwise the
 *     amount to reach, or null when it can't be worked out
 * @param lockedReason a stable code for what must happen before the step has a target, or null
 * @param recovery {@code keeps} or {@code earns_back} on a failing step of the rank in recovery
 * @param daysLeft with {@code keeps}, the days left to meet the rule again
 * @param recoveryRank with a recovery tag, the rank it keeps or earns back (the rank at risk, or
 *     the rank dropped from), which can sit above this step's own rank; null otherwise
 * @param route for a low-rate loan that isn't covered, {@code pay_off} or {@code build_cover}; null
 *     for steps that offer no route
 * @param goal the goal, only for action {@code goal}
 */
public record PlanStep(
        String id,
        Rank rank,
        String action,
        int partIndex,
        int partCount,
        UUID accountId,
        BigDecimal current,
        BigDecimal target,
        BigDecimal apr,
        String lockedReason,
        String hint,
        UUID hintAccountId,
        boolean done,
        String recovery,
        Integer daysLeft,
        Rank recoveryRank,
        String route,
        PlanGoal goal) {

    /** A life event with nothing to save for: it takes no money and is never Step 1. */
    boolean isPureCostChange() {
        return goal != null && goal.isPureCostChange();
    }

    PlanStep numbered(int index, int count) {
        return new PlanStep(
                id,
                rank,
                action,
                index,
                count,
                accountId,
                current,
                target,
                apr,
                lockedReason,
                hint,
                hintAccountId,
                done,
                recovery,
                daysLeft,
                recoveryRank,
                route,
                goal);
    }

    /** This step, done, as its rank's only part. */
    PlanStep finished() {
        return new PlanStep(
                id,
                rank,
                action,
                1,
                1,
                accountId,
                current,
                target,
                apr,
                lockedReason,
                hint,
                hintAccountId,
                true,
                recovery,
                daysLeft,
                recoveryRank,
                route,
                goal);
    }

    PlanStep recovering(String tag, Integer days, Rank kept) {
        return new PlanStep(
                id,
                rank,
                action,
                partIndex,
                partCount,
                accountId,
                current,
                target,
                apr,
                lockedReason,
                hint,
                hintAccountId,
                done,
                tag,
                days,
                kept,
                route,
                goal);
    }
}
