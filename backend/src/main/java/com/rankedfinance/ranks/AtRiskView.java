package com.rankedfinance.ranks;

/**
 * A held rank that will be lost in daysLeft more days below it. shortfall is today's progress for
 * that rank.
 */
public record AtRiskView(String rank, int daysLeft, ProgressView shortfall) {}
