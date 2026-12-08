package com.rankedfinance.ranks;

/**
 * A held rank that will be lost in daysLeft more days below it. Ranks stack, so the rank at risk is
 * often fine on its own and a lower one slipped: causeRank is the key of the lowest rank at or
 * below it that today's numbers don't meet, where the problem starts. shortfall is the progress
 * that keeps the rank at risk: that of the highest unmet rank on the same measure as the cause,
 * since every rank from the cause up must be met. reason is that rank's lockedReason code (such as
 * "enter_apr") when the fix is something to do rather than an amount, or null.
 */
public record AtRiskView(
        String rank, int daysLeft, String causeRank, ProgressView shortfall, String reason) {}
