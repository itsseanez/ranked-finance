package com.rankedfinance.sync;

import java.time.Instant;
import java.util.UUID;

/**
 * A connection as the API sends it: never its credential or the provider's id for it. status is
 * {@code active}, {@code needs_reconnect}, or {@code revoked}; disconnectAt is when the bank will
 * end access unless the owner reconnects, or null.
 */
public record ConnectionResponse(
        UUID id,
        String provider,
        String institutionName,
        String status,
        Instant lastSuccessfulUpdate,
        Instant disconnectAt,
        boolean newAccountsAvailable) {

    static ConnectionResponse of(Connection c) {
        return new ConnectionResponse(
                c.id(),
                c.provider(),
                c.institutionName(),
                c.status(),
                c.lastSuccessfulUpdate(),
                c.disconnectAt(),
                c.newAccountsAvailable());
    }
}
