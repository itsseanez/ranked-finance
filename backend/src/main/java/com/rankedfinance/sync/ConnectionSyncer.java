package com.rankedfinance.sync;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.AccountSource;
import com.rankedfinance.accounts.AccountsChanged;
import com.rankedfinance.accounts.NewLinkedAccount;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.user.HouseholdRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs one full sync of a connection: accounts, balances, and transactions, all or nothing.
 *
 * <p>Each run happens inside one database transaction that starts by locking the connection's row
 * ({@code select ... for no key update}), so a second sync of the same connection waits until the
 * first commits and then starts from the cursor the first one saved. After the provider calls and
 * before the first row write it takes the {@link HouseholdWriteLock}, so a Review change of the
 * same household's rows never interleaves with the writes. A {@link ProviderException} rolls the
 * whole run back; only then, in a fresh transaction, is the connection's status changed.
 *
 * <p>Saving transactions publishes {@link TransactionsChanged} inside that same transaction, and
 * the {@code categories} module handles it before the commit (ADR 0021).
 *
 * <p>A sync works for the connection's household, not for a person: it reads and writes by
 * household and connection, and new accounts belong to whoever linked the bank, with the visibility
 * they chose then. So it keeps working after that person leaves the household, or while they work
 * in another one.
 */
@Service
public class ConnectionSyncer {

    private final ConnectionRepository connections;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final HouseholdRepository households;
    private final HouseholdWriteLock writeLock;
    private final TokenCipher cipher;
    private final ObjectProvider<DataProvider> providers;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ConnectionSyncer(
            ConnectionRepository connections,
            AccountRepository accounts,
            TransactionRepository transactions,
            HouseholdRepository households,
            HouseholdWriteLock writeLock,
            TokenCipher cipher,
            ObjectProvider<DataProvider> providers,
            PlatformTransactionManager transactionManager,
            ApplicationEventPublisher events,
            Clock clock) {
        this.connections = connections;
        this.accounts = accounts;
        this.transactions = transactions;
        this.households = households;
        this.writeLock = writeLock;
        this.cipher = cipher;
        this.providers = providers;
        // TransactionTemplate is Spring's BEGIN ... COMMIT in code: execute(callback) runs the
        // callback in one transaction, commits when it returns, and rolls back when it throws.
        this.transaction = new TransactionTemplate(transactionManager);
        // ApplicationEventPublisher is Spring's in-process event bus, like an EventEmitter: other
        // modules subscribe without this class knowing about them.
        this.events = events;
        this.clock = clock;
    }

    public SyncOutcome sync(UUID householdId, UUID connectionId) {
        return run(householdId, connectionId, true).outcome();
    }

    /**
     * The accounts step only, for the screen straight after Link. Transactions come later. The
     * result names the accounts left out (another currency) so the screen can list them.
     */
    public ImportResult importAccounts(UUID householdId, UUID connectionId) {
        return run(householdId, connectionId, false);
    }

    private ImportResult run(UUID householdId, UUID connectionId, boolean withTransactions) {
        try {
            return transaction.execute(
                    status -> syncLocked(householdId, connectionId, withTransactions));
        } catch (ProviderException e) {
            return outcome(recordFailure(householdId, connectionId, e.kind()));
        }
    }

    private static ImportResult outcome(SyncOutcome outcome) {
        return new ImportResult(outcome, List.of());
    }

    private ImportResult syncLocked(UUID householdId, UUID connectionId, boolean withTransactions) {
        Optional<Connection> locked = connections.lockForSync(householdId, connectionId);
        if (locked.isEmpty() || "removed".equals(locked.get().status())) {
            return outcome(SyncOutcome.REMOVED);
        }
        Connection connection = locked.get();
        DataProvider provider = providerFor(connection.provider());
        if (provider == null) {
            return outcome(SyncOutcome.FAILED);
        }
        var credential = new ProviderCredential(cipher.decrypt(connection.encryptedCredential()));
        LocalDate today = clock.instant().atZone(households.timeZone(householdId)).toLocalDate();

        // Every provider call first: a first history sync can page for many seconds, and the
        // household's own changes shouldn't wait for it.
        List<ProviderAccount> incoming = provider.listAccounts(credential);
        TransactionBatch batch = null;
        Instant updated = null;
        if (withTransactions) {
            batch = provider.syncTransactions(credential, connection.syncCursor());
            updated = provider.lastSuccessfulUpdate(credential);
        }

        // Then the household write lock, before the first row write, so this sync and a Review
        // change of the same household's rows run one after the other instead of locking rows in
        // different orders and deadlocking. Order: connection row, then household lock. Nothing
        // that takes the household lock first goes on to lock a connection row, so the order
        // can't form a cycle.
        writeLock.lock(householdId);
        // Heard once this sync commits, so the rank is worked out from the new balances at once.
        events.publishEvent(new AccountsChanged(householdId));
        SavedAccounts saved = saveAccounts(householdId, connection, incoming, today);
        if (withTransactions) {
            saveTransactions(householdId, saved.ids(), batch);
            connections.saveSyncResult(
                    householdId,
                    connectionId,
                    batch.nextCursor(),
                    updated != null ? updated : connection.lastSuccessfulUpdate());
        }
        return new ImportResult(SyncOutcome.SYNCED, saved.skipped());
    }

    /** Every known account's id by its provider id, and the new accounts the plan left out. */
    private record SavedAccounts(Map<String, UUID> ids, List<SkippedAccount> skipped) {}

    private SavedAccounts saveAccounts(
            UUID householdId,
            Connection connection,
            List<ProviderAccount> listed,
            LocalDate today) {
        // An account the owner deleted is tombstoned, and the provider may still list it. Checked
        // here, inside the connection lock that a delete also takes, so a delete that committed
        // before this sync got the lock is always seen. Dropped before planning, it gets no row
        // or snapshot, and with no id in the map below its transactions are skipped too.
        List<ProviderAccount> incoming =
                listed.stream()
                        .filter(
                                a ->
                                        !accounts.isTombstoned(
                                                householdId,
                                                connection.id(),
                                                a.providerAccountId()))
                        .toList();
        List<Account> onConnection = accounts.findOnConnectionForJob(householdId, connection.id());
        UUID owner = connection.linkedByUserId();
        String visibility = connection.defaultVisibility();
        // A new account asks "same as …?" only about an account everyone who sees it may see: a
        // shared one asks about shared accounts only (a private one would show to everyone in
        // the question); a private one, which only its owner sees, about the owner's accounts.
        List<Account> openManual =
                (Visibility.PRIVATE.equals(visibility)
                                ? accounts.findAll(householdId, owner)
                                : accounts.findShared(householdId))
                        .stream()
                                .filter(
                                        a ->
                                                a.source() == AccountSource.MANUAL
                                                        && a.closedOn() == null)
                                .toList();
        AccountPlan plan =
                LinkedAccountPlanner.plan(
                        onConnection,
                        incoming,
                        openManual,
                        connection.institutionName(),
                        households.homeCurrency(householdId),
                        today);

        Map<String, UUID> ids = new HashMap<>();
        onConnection.forEach(a -> ids.put(a.providerAccountId(), a.id()));
        for (AccountPlan.Insert insert : plan.inserts()) {
            ProviderAccount a = insert.account();
            UUID id =
                    accounts.insertLinked(
                            householdId,
                            owner,
                            visibility,
                            new NewLinkedAccount(
                                    connection.id(),
                                    a.providerAccountId(),
                                    a.name(),
                                    connection.institutionName(),
                                    a.mask(),
                                    a.rawType(),
                                    a.rawSubtype(),
                                    a.kind(),
                                    a.kindConfirmed(),
                                    a.currency(),
                                    a.apr(),
                                    a.minimumPayment(),
                                    a.lastStatementBalance(),
                                    a.lastPaymentAmount(),
                                    a.lastStatementInterest(),
                                    insert.possibleDuplicateOf()));
            ids.put(a.providerAccountId(), id);
            snapshot(householdId, id, today, a.currentBalance());
        }
        for (AccountPlan.Update update : plan.updates()) {
            accounts.updateLinked(householdId, update.accountId(), update.change());
            snapshot(householdId, update.accountId(), today, update.balance());
        }
        for (AccountPlan.Close close : plan.closes()) {
            accounts.closeByProvider(householdId, close.accountId(), close.closedOn());
        }
        for (UUID id : plan.reopens()) {
            accounts.reopenByProvider(householdId, id);
        }
        List<SkippedAccount> skipped =
                plan.skipped().stream()
                        .map(s -> new SkippedAccount(s.name(), s.currency()))
                        .toList();
        return new SavedAccounts(ids, skipped);
    }

    private void snapshot(UUID householdId, UUID accountId, LocalDate today, BigDecimal balance) {
        if (balance != null) {
            accounts.upsertSnapshot(householdId, accountId, today, balance);
        }
    }

    private void saveTransactions(
            UUID householdId, Map<String, UUID> accountIds, TransactionBatch batch) {
        Set<YearMonth> months = new HashSet<>();
        Set<UUID> saved = new HashSet<>();
        List<MerchantLogosOffered.OfferedLogo> logos = new ArrayList<>();
        // Rows are deleted only after the loop: Plaid lists a pending row's id in removed in the
        // same batch that adds its posted row, and the posted row must first carry its category.
        List<String> toDelete = new ArrayList<>(batch.removedIds());
        for (ProviderTransaction t :
                Stream.concat(batch.added().stream(), batch.modified().stream()).toList()) {
            if (t.replacesPendingId() != null) {
                toDelete.add(t.replacesPendingId());
            }
            UUID accountId = accountIds.get(t.providerAccountId());
            // No id means the account was skipped (another currency) or deleted by the owner
            // (tombstoned), so its rows are too.
            if (accountId == null) {
                continue;
            }
            UpsertedTransaction upserted = transactions.upsert(householdId, accountId, t);
            UUID id = upserted.id();
            saved.add(id);
            months.add(YearMonth.from(t.date()));
            if (t.merchantLogoUrl() != null) {
                logos.add(
                        new MerchantLogosOffered.OfferedLogo(
                                t.merchant(), t.description(), t.merchantLogoUrl()));
            }
            // A modified row can move to another month; the month it left changed too.
            if (upserted.previousDateOrNull() != null) {
                months.add(YearMonth.from(upserted.previousDateOrNull()));
            }
            // A posted row keeps the category you set on its pending row, so carry it over
            // before the pending row is deleted below (whether it came in removed or not).
            if (t.replacesPendingId() != null) {
                transactions.carryCategory(householdId, t.replacesPendingId(), id);
            }
        }
        addMonths(months, transactions.deleteByProviderIds(householdId, toDelete));
        // Still inside the sync's transaction: listeners run before it commits (ADR 0021).
        events.publishEvent(new TransactionsChanged(householdId, saved, months));
        if (!logos.isEmpty()) {
            events.publishEvent(new MerchantLogosOffered(householdId, logos));
        }
    }

    private static void addMonths(Set<YearMonth> months, List<LocalDate> dates) {
        dates.forEach(d -> months.add(YearMonth.from(d)));
    }

    private SyncOutcome recordFailure(
            UUID householdId, UUID connectionId, ProviderException.Kind kind) {
        return switch (kind) {
            case LOGIN_REQUIRED -> {
                setStatus(householdId, connectionId, "needs_reconnect");
                yield SyncOutcome.LOGIN_REQUIRED;
            }
            case REVOKED, NOT_FOUND -> {
                setStatus(householdId, connectionId, "revoked");
                yield SyncOutcome.REVOKED;
            }
            case UNAVAILABLE -> SyncOutcome.UNAVAILABLE;
            case FAILED -> SyncOutcome.FAILED;
        };
    }

    // Locks the row again so a connection someone removed in the meantime stays removed.
    private void setStatus(UUID householdId, UUID connectionId, String status) {
        transaction.executeWithoutResult(
                tx ->
                        connections
                                .lockForSync(householdId, connectionId)
                                .filter(c -> !"removed".equals(c.status()))
                                .ifPresent(
                                        c ->
                                                connections.setStatus(
                                                        householdId, connectionId, status)));
    }

    private DataProvider providerFor(String id) {
        return providers.orderedStream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
    }
}
