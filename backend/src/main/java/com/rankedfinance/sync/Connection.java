package com.rankedfinance.sync;

import java.time.Instant;
import java.util.UUID;

/**
 * A bank connection. It belongs to its household; {@code linkedByUserId} is who linked it, and owns
 * the accounts its syncs bring in, which get {@code defaultVisibility} ("shared" or "private").
 */
public record Connection(
        UUID id,
        UUID householdId,
        UUID linkedByUserId,
        String defaultVisibility,
        String provider,
        String externalId,
        String institutionId,
        String institutionName,
        byte[] encryptedCredential,
        String status,
        String syncCursor,
        Instant lastSuccessfulUpdate,
        Instant disconnectAt,
        boolean newAccountsAvailable,
        Instant lastSyncAttemptAt) {

    // A record's default toString prints every field; the encrypted credential must never reach a
    // log.
    @Override
    public String toString() {
        return "Connection[id=%s, provider=%s, externalId=%s, institutionName=%s, status=%s]"
                .formatted(id, provider, externalId, institutionName, status);
    }
}
