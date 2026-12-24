package com.rankedfinance.user;

import java.time.ZoneId;
import java.util.UUID;

/**
 * One row of {@code households}. The time zone is null until the browser reports one at first
 * sign-in.
 *
 * @param country {@code US} or {@code CA}, for the comparison with other households
 * @param referenceUserId the person whose About you decides the household's comparison group, as an
 *     admin set it; null means the fallback (the longest-standing admin)
 */
public record Household(
        UUID id,
        String name,
        ZoneId timeZone,
        String homeCurrency,
        String country,
        UUID referenceUserId) {}
