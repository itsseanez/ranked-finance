package com.rankedfinance.user;

import java.util.UUID;

/**
 * An admin or member of a household with their About you, for picking who the household is compared
 * with and adding up its income before tax. Guests own no money in the household, so {@link
 * HouseholdRepository#comparisonPeople} never lists them.
 */
public record ComparisonPerson(UUID userId, String displayName, Role role, AboutYou about) {}
