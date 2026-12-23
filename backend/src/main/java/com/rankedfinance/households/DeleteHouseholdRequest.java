package com.rankedfinance.households;

/** The household's name, typed to confirm deleting it with all its accounts and history. */
public record DeleteHouseholdRequest(String confirmName) {}
