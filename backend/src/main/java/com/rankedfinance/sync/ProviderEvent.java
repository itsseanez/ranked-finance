package com.rankedfinance.sync;

import java.time.Instant;

/**
 * What a provider webhook means for us, in provider-neutral terms. {@code externalId} is the
 * provider's id for the connection (Plaid's {@code item_id}). A sealed interface lists every
 * allowed implementation, so a {@code switch} over it can be checked for completeness, much like a
 * TypeScript discriminated union.
 */
public sealed interface ProviderEvent {

    record SyncAvailable(String externalId) implements ProviderEvent {}

    record LoginRequired(String externalId) implements ProviderEvent {}

    record DisconnectSoon(String externalId, Instant at) implements ProviderEvent {}

    record Revoked(String externalId) implements ProviderEvent {}

    record NewAccountsAvailable(String externalId) implements ProviderEvent {}

    record Ignored(String reason) implements ProviderEvent {}
}
