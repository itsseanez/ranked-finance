package com.rankedfinance.sync;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * One bank-data source (ADR 0007). Everything outside {@code sync/} sees providers only through
 * this interface and its records, never a provider's own types. Calls that reach the provider throw
 * {@link ProviderException} on failure.
 */
public interface DataProvider {

    /** The value stored in {@code connections.provider}, e.g. {@code "plaid"}. */
    String id();

    /** Starts the provider's connect flow and returns the token the frontend opens it with. */
    String startConnect(UUID userId, ConnectMode mode);

    /** Finishes a new connection from the one-time code the frontend got back. */
    NewConnection completeConnect(String oneTimeCode);

    /** Ends the connection at the provider. A connection that is already gone counts as done. */
    void disconnect(ProviderCredential credential);

    List<ProviderAccount> listAccounts(ProviderCredential credential);

    /**
     * Every change since {@code cursorOrNull} (null means the full history), as one complete run.
     * The caller saves the rows and {@link TransactionBatch#nextCursor()} together.
     */
    TransactionBatch syncTransactions(ProviderCredential credential, String cursorOrNull);

    /** When the provider last refreshed this connection's data, or null when unknown. */
    Instant lastSuccessfulUpdate(ProviderCredential credential);

    /** The webhook's meaning, or empty when its signature doesn't verify. */
    Optional<ProviderEvent> parseWebhook(byte[] rawBody, Map<String, String> headers);
}
