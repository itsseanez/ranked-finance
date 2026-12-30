package com.rankedfinance.households;

/**
 * Household settings to change; a field left out stays as it is. The home currency is set once,
 * when the household is created: sending {@code homeCurrency} is refused (400), so a client never
 * thinks it changed.
 *
 * @param country {@code US} or {@code CA}
 */
public record UpdateHouseholdRequest(
        String name, String timeZone, String homeCurrency, String country) {}
