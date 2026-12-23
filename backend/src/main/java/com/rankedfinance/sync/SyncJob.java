package com.rankedfinance.sync;

import java.util.UUID;

/** A claimed sync job: the worker runs it inside {@code householdId}. */
public record SyncJob(UUID id, UUID householdId, UUID connectionId, int attempts) {}
