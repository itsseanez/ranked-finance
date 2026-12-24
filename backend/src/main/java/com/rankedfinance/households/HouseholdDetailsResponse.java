package com.rankedfinance.households;

import java.util.List;
import java.util.UUID;

/**
 * The current household with its people, for its settings page.
 *
 * @param timeZone the IANA zone that decides "today" for everyone in it; null until the first
 *     admin's browser reports one
 * @param homeCurrency the currency its totals add up in, set once when it was created
 * @param people everyone in it, oldest membership first
 * @param referenceUserId the reference person an admin chose; null when none is (or the one chosen
 *     left, was removed, or became a guest)
 * @param effectiveReferenceUserId the person whose About you decides the comparison group: {@code
 *     referenceUserId}, else the longest-standing admin
 * @param country {@code US} or {@code CA}
 */
public record HouseholdDetailsResponse(
        UUID id,
        String name,
        String timeZone,
        String homeCurrency,
        List<PersonResponse> people,
        UUID referenceUserId,
        UUID effectiveReferenceUserId,
        String country) {}
