package com.rankedfinance.user;

import java.time.ZoneId;
import java.util.UUID;

/**
 * One row of {@code households}. The time zone is null until the browser reports one at first
 * sign-in.
 *
 * @param country {@code US} or {@code CA}, for the comparison with other households
 */
public record Household(
        UUID id, String name, ZoneId timeZone, String homeCurrency, String country) {}
