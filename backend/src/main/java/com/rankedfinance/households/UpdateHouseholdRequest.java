package com.rankedfinance.households;

import java.util.UUID;

/**
 * Household settings to change; a field left out stays as it is. The home currency is set once,
 * when the household is created: sending {@code homeCurrency} is refused (400), so a client never
 * thinks it changed.
 *
 * @param referenceUserId the person whose About you decides the household's comparison group; an
 *     admin or member of this household
 * @param country {@code US} or {@code CA}
 */
public record UpdateHouseholdRequest(
        String name, String timeZone, String homeCurrency, UUID referenceUserId, String country) {}
