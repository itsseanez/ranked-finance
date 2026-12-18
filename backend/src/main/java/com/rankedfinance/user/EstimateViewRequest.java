package com.rankedfinance.user;

/**
 * The estimate view to use for projected dates: {@code conservative}, {@code standard}, or {@code
 * generous}.
 */
public record EstimateViewRequest(String estimateView) {}
