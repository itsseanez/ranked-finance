package com.rankedfinance.households;

import java.time.ZoneId;
import java.util.UUID;

/**
 * One row of {@code households}. The time zone is null until the browser reports one at first
 * sign-in.
 */
public record Household(UUID id, String name, ZoneId timeZone, String homeCurrency) {}
