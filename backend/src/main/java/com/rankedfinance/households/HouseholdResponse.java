package com.rankedfinance.households;

import java.util.UUID;

/** A household that was just created. */
public record HouseholdResponse(UUID id, String name) {}
