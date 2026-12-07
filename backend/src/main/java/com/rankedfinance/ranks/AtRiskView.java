package com.rankedfinance.ranks;

/**
 * A held rank that will be lost in daysLeft more days below it. Ranks stack, so the rank at risk is
 * often fine on its own and a lower one slipped: causeRank is the key of the lowest rank at or
 * below it that today's numbers don't meet, and shortfall is today's progress for that rank, which
 * is where the fix is.
 */
public record AtRiskView(String rank, int daysLeft, String causeRank, ProgressView shortfall) {}
