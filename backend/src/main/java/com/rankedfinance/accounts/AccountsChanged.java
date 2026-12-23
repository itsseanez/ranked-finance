package com.rankedfinance.accounts;

import java.util.UUID;

/**
 * Published inside every transaction that changes a household's accounts or their balances: a
 * change made by hand, a new asset or home value, a sync, a disconnect. Listeners that wait for the
 * commit (the rank evaluation) then see the saved rows; if the transaction rolls back, they never
 * hear of it.
 */
public record AccountsChanged(UUID householdId) {}
