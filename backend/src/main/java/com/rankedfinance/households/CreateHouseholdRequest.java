package com.rankedfinance.households;

/**
 * A new household. {@code timeZone} is the creator's browser zone (IANA, such as {@code
 * America/Toronto}); {@code homeCurrency} is USD or CAD and can't change later.
 */
public record CreateHouseholdRequest(String name, String homeCurrency, String timeZone) {}
