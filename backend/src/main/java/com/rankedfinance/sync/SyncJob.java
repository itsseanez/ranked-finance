package com.rankedfinance.sync;

import java.util.UUID;

public record SyncJob(UUID id, UUID userId, UUID connectionId, int attempts) {}
