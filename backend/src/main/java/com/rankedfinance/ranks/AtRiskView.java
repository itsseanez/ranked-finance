package com.rankedfinance.ranks;

import java.util.List;

/**
 * A held rank that will be lost after daysLeft more days with a rule unmet. Ranks stack, so the
 * rank at risk is often fine on its own and a lower one slipped: causeRank is the key of the rule
 * at or below it whose grace runs out first. shortfall is the progress that keeps the rank at risk:
 * that of the highest unmet rank on the same measure as the cause, since every rank from the cause
 * up must be met. reason is that rank's lockedReason code (such as "enter_apr") when the fix is
 * something to do rather than an amount, or null. accounts lists the linked accounts to reconnect
 * and is empty unless reason is "reconnect_account".
 */
public record AtRiskView(
        String rank,
        int daysLeft,
        String causeRank,
        ProgressView shortfall,
        String reason,
        List<AtRiskAccountView> accounts) {}
