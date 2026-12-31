package com.rankedfinance.plan;

import java.util.List;

/**
 * The Plan page. Money crosses as decimal strings.
 *
 * @param payoffOrder {@code highest_apr} or {@code smallest_balance}
 * @param freePerMonth money free for the plan each month (income minus expenses, or {@code 0.00}
 *     while {@code cashFlowBlocked}); null with too little history, and then {@code income}, {@code
 *     expenses}, and {@code months} are null too
 * @param months how many complete months the averages read
 * @param reached the ranks already reached, lowest first, as keys
 * @param reachedSteps those ranks' steps, shown when the "Reached" line expands
 * @param route everything still to do, in order
 * @param incomeMode {@code steady} when the plan counts on the household's income sources, or
 *     {@code history} when it has none active and {@code income} is the average of what came in
 * @param incomeSummary the active income sources, oldest first; empty for {@code history}
 * @param extraPay pay above the steady amount; null for {@code history} and when there was none
 * @param workMore what extra shifts would do; null when no source has shifts to pick up, when the
 *     plan has no dates, and while {@code cashFlowBlocked}
 * @param cashFlowBlocked true when spending passed income two months in a row: the route starts
 *     with a {@code cash_flow} section and every other unfinished step is waiting
 */
public record PlanResponse(
        String currency,
        String payoffOrder,
        String freePerMonth,
        String income,
        String expenses,
        Integer months,
        List<String> reached,
        List<PlanStepView> reachedSteps,
        List<PlanSectionView> route,
        String incomeMode,
        List<IncomeSummaryItem> incomeSummary,
        ExtraPayView extraPay,
        WorkMoreView workMore,
        boolean cashFlowBlocked) {}
