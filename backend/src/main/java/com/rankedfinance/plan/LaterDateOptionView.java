package com.rankedfinance.plan;

import java.time.LocalDate;

/**
 * The whole amount, on the date the plan reaches it.
 *
 * @param monthsLater calendar months after the target date, at least 1
 */
public record LaterDateOptionView(LocalDate projectedOn, String targetAmount, int monthsLater) {}
