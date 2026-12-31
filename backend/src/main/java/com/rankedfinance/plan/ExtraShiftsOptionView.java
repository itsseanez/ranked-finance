package com.rankedfinance.plan;

import java.time.LocalDate;

/**
 * The whole amount by its target date, by working more. Only sent when an income source has shifts
 * to pick up.
 *
 * @param estimated true when no one entered what a shift pays
 * @param projectedOn when the plan then reaches it, on or before the target date
 */
public record ExtraShiftsOptionView(
        int extraShiftsPerWeek,
        String sourceName,
        String sourceType,
        String shiftPay,
        boolean estimated,
        String addedMonthly,
        LocalDate projectedOn) {}
