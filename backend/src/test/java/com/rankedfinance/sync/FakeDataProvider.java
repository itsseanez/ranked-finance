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

    /**
     * The household each {@link #listAccounts} call ran in (HouseholdContext), as text so "none"
     * can be recorded too.
     */
    public final List<String> householdsSeen = new CopyOnWriteArrayList<>();

    /** What {@link #startConnect} returns, and the modes it was called with. */
    public volatile String linkToken = "link-sandbox-token";

    public final List<ConnectMode> modesSeen = new CopyOnWriteArrayList<>();

    /** What {@link #completeConnect} returns; set {@link #connectFailure} to make it throw. */
    public volatile NewConnection newConnection;

    /** When set, {@link #startConnect} and {@link #completeConnect} throw it. */
    public volatile ProviderException connectFailure;

    public final AtomicInteger completeConnectCalls = new AtomicInteger();

    /** When set, {@link #disconnect} throws it. */
    public volatile ProviderException disconnectFailure;

    /** The secret of every credential {@link #disconnect} was called with. */
    public final List<String> disconnected = new CopyOnWriteArrayList<>();

    private volatile CountDownLatch firstListEntered;
    private volatile CountDownLatch firstListRelease;
    private volatile CountDownLatch syncEntered;
    private volatile CountDownLatch syncRelease;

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
        householdsSeen.clear();
        linkToken = "link-sandbox-token";
        modesSeen.clear();
        newConnection = null;
        connectFailure = null;
        completeConnectCalls.set(0);
        disconnectFailure = null;
        disconnected.clear();
        firstListEntered = null;
        firstListRelease = null;
        syncEntered = null;
        syncRelease = null;
    }

    /** Each syncTransactions call counts down {@code entered}, then waits for {@code release}. */
    public void blockSyncTransactions(CountDownLatch entered, CountDownLatch release) {
        syncEntered = entered;
        syncRelease = release;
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
        householdsSeen.add(
                com.rankedfinance.common.HouseholdContext.current()
                        .map(UUID::toString)
                        .orElse("none"));
        int call = listAccountsCalls.incrementAndGet();
        if (call == 1 && firstListRelease != null) {
            firstListEntered.countDown();
            await(firstListRelease);
        }
        if (listAccountsFailure != null) {
            throw listAccountsFailure;
        }
        return accounts;
    }

    // Bounded so a regression fails the test instead of hanging the build.
    private static void await(CountDownLatch release) {
        try {
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("never released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Override
    public TransactionBatch syncTransactions(ProviderCredential credential, String cursorOrNull) {
        cursorsSeen.add(cursorOrNull);
        if (syncRelease != null) {
            syncEntered.countDown();
            await(syncRelease);
        }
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
        modesSeen.add(mode);
        if (connectFailure != null) {
            throw connectFailure;
        }
        return linkToken;
    }

    @Override
    public NewConnection completeConnect(String oneTimeCode) {
        completeConnectCalls.incrementAndGet();
        if (connectFailure != null) {
            throw connectFailure;
        }
        return newConnection;
    }

    @Override
    public void disconnect(ProviderCredential credential) {
        if (disconnectFailure != null) {
            throw disconnectFailure;
        }
        disconnected.add(credential.secret());
    }

    @Override
    public Optional<ProviderEvent> parseWebhook(byte[] rawBody, Map<String, String> headers) {
        if (webhookFailure != null) {
            throw webhookFailure;
        }
        return webhookResult;
    }
}
