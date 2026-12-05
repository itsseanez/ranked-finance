package com.rankedfinance.sync;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A {@link DataProvider} with canned answers, for tests of the code that calls providers. Set the
 * fields a test cares about; {@link #reset()} puts everything back between tests when the fake is a
 * shared bean.
 */
public class FakeDataProvider implements DataProvider {

    public static final String ID = "plaid";

    public volatile List<ProviderAccount> accounts = List.of();
    public volatile TransactionBatch batch = emptyBatch(null);
    public volatile Instant lastSuccessfulUpdate = Instant.parse("2026-12-06T07:00:00Z");
    public volatile ProviderException listAccountsFailure;
    public volatile ProviderException syncFailure;

    /** What {@link #parseWebhook} answers; empty means the signature didn't verify. */
    public volatile Optional<ProviderEvent> webhookResult = Optional.empty();

    /** When set, {@link #parseWebhook} throws it (a verified body that isn't JSON). */
    public volatile RuntimeException webhookFailure;

    /** Every cursor {@link #syncTransactions} was called with, in order (null for the first). */
    public final List<String> cursorsSeen = new CopyOnWriteArrayList<>();

    /** Every secret the fake was handed, to check the credential was decrypted. */
    public final List<String> secretsSeen = new CopyOnWriteArrayList<>();

    public final AtomicInteger listAccountsCalls = new AtomicInteger();

    private volatile CountDownLatch firstListEntered;
    private volatile CountDownLatch firstListRelease;

    public void reset() {
        accounts = List.of();
        batch = emptyBatch(null);
        lastSuccessfulUpdate = Instant.parse("2026-12-06T07:00:00Z");
        listAccountsFailure = null;
        syncFailure = null;
        webhookResult = Optional.empty();
        webhookFailure = null;
        cursorsSeen.clear();
        secretsSeen.clear();
        listAccountsCalls.set(0);
        firstListEntered = null;
        firstListRelease = null;
    }

    /** The first listAccounts call counts down {@code entered}, then waits for {@code release}. */
    public void blockFirstListAccounts(CountDownLatch entered, CountDownLatch release) {
        firstListEntered = entered;
        firstListRelease = release;
    }

    public static TransactionBatch emptyBatch(String nextCursor) {
        return new TransactionBatch(List.of(), List.of(), List.of(), nextCursor);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<ProviderAccount> listAccounts(ProviderCredential credential) {
        secretsSeen.add(credential.secret());
        int call = listAccountsCalls.incrementAndGet();
        if (call == 1 && firstListRelease != null) {
            firstListEntered.countDown();
            try {
                // Bounded so a regression fails the test instead of hanging the build.
                if (!firstListRelease.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("never released");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        if (listAccountsFailure != null) {
            throw listAccountsFailure;
        }
        return accounts;
    }

    @Override
    public TransactionBatch syncTransactions(ProviderCredential credential, String cursorOrNull) {
        cursorsSeen.add(cursorOrNull);
        if (syncFailure != null) {
            throw syncFailure;
        }
        return batch;
    }

    @Override
    public Instant lastSuccessfulUpdate(ProviderCredential credential) {
        return lastSuccessfulUpdate;
    }

    @Override
    public String startConnect(UUID userId, ConnectMode mode) {
        throw new UnsupportedOperationException();
    }

    @Override
    public NewConnection completeConnect(String oneTimeCode) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void disconnect(ProviderCredential credential) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Optional<ProviderEvent> parseWebhook(byte[] rawBody, Map<String, String> headers) {
        if (webhookFailure != null) {
            throw webhookFailure;
        }
        return webhookResult;
    }
}
