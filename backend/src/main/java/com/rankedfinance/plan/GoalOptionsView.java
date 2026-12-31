package com.rankedfinance.plan;

/**
 * What would make a goal work when it isn't reachable at this pace. Each is null when it doesn't
 * apply, and at least one is set. The person picks; none is a recommendation.
 */
public record GoalOptionsView(
        LaterDateOptionView laterDate,
        SmallerGoalOptionView smallerGoal,
        SpendLessOptionView spendLess,
        ExtraShiftsOptionView extraShifts) {}
