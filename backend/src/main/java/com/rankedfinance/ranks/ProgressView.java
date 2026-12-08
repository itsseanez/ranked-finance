package com.rankedfinance.ranks;

/**
 * Today's progress toward one rank. kind says which fields are set; the rest are null.
 *
 * <ul>
 *   <li>"target": current, target, and percent (a whole number from 0 to 100).
 *   <li>"remaining": count debts in the way, owing amount in total.
 *   <li>"parts": debt (a "remaining") and invested (a "target").
 *   <li>"none": nothing to measure yet.
 * </ul>
 */
public record ProgressView(
        String kind,
        String current,
        String target,
        Integer percent,
        Integer count,
        String amount,
        ProgressView debt,
        ProgressView invested) {}
