package com.rankedfinance.accounts;

import java.util.UUID;

/**
 * Published inside the transaction that folded a linked account into a manual one, so listeners can
 * rebuild what depends on the account's transactions and snapshots before it commits.
 *
 * @param accountId the account that's left (the manual account's id)
 */
public record AccountsMerged(UUID householdId, UUID accountId) {}
