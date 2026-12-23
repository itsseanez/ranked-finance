package com.rankedfinance.sync;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.AccountService;
import com.rankedfinance.accounts.AccountSource;
import com.rankedfinance.accounts.AccountsChanged;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.sync.plaid.PlaidProperties;
import com.rankedfinance.user.UserRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Linking, repairing, and removing bank connections. Provider calls happen outside any database
 * transaction, and a failed one changes nothing. Provider error messages never reach a problem
 * detail; each failure becomes one of our own codes.
 */
@Service
public class ConnectionService {

    private static final String PLAID = WebhookEvents.PROVIDER;
    private static final String REMOVED = "removed";

    private final ConnectionRepository connections;
    private final AccountRepository accounts;
    private final AccountService accountService;
    private final ConnectionSyncer syncer;
    private final SyncJobRepository jobs;
    private final TokenCipher cipher;
    private final UserRepository users;
    private final ObjectProvider<DataProvider> providers;
    private final PlaidProperties plaid;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public ConnectionService(
            ConnectionRepository connections,
            AccountRepository accounts,
            AccountService accountService,
            ConnectionSyncer syncer,
            SyncJobRepository jobs,
            TokenCipher cipher,
            UserRepository users,
            ObjectProvider<DataProvider> providers,
            PlaidProperties plaid,
            PlatformTransactionManager transactionManager,
            ApplicationEventPublisher events,
            Clock clock) {
        this.connections = connections;
        this.accounts = accounts;
        this.accountService = accountService;
        this.syncer = syncer;
        this.jobs = jobs;
        this.cipher = cipher;
        this.users = users;
        this.providers = providers;
        this.plaid = plaid;
        this.transaction = new TransactionTemplate(transactionManager);
        this.events = events;
        this.clock = clock;
    }

    public ConnectionsResponse list(UUID userId) {
        boolean configured = provider(PLAID) != null;
        List<ConnectionResponse> visible =
                connections.findAll(userId).stream()
                        .filter(c -> !REMOVED.equals(c.status()))
                        .map(ConnectionResponse::of)
                        .toList();
        return new ConnectionsResponse(
                configured,
                configured ? plaid.itemLimit() : null,
                connections.countAll(userId, PLAID),
                visible);
    }

    /** A token for linking a new bank, refused once the lifetime item limit is used up. */
    public LinkTokenResponse newLinkToken(UUID userId) {
        DataProvider provider = requirePlaid();
        Integer limit = plaid.itemLimit();
        if (limit != null && connections.countAll(userId, PLAID) >= limit) {
            throw new ApiException(
                    ErrorCode.CONNECTION_LIMIT_REACHED,
                    "This server has used all " + limit + " of its bank connections.");
        }
        return linkToken(provider, userId, new ConnectMode.New());
    }

    /** A token for repairing a login ({@code reconnect}) or picking more accounts. */
    public LinkTokenResponse linkToken(UUID userId, UUID connectionId, LinkTokenRequest request) {
        Connection connection = find(userId, connectionId);
        String mode = request == null ? null : request.mode();
        if (!"reconnect".equals(mode) && !"add_accounts".equals(mode)) {
            throw ApiException.invalidField("mode", "Use reconnect or add_accounts.");
        }
        DataProvider provider = requireProvider(connection.provider());
        ProviderCredential credential = credential(connection);
        ConnectMode connectMode =
                "reconnect".equals(mode)
                        ? new ConnectMode.Reconnect(credential)
                        : new ConnectMode.AddAccounts(credential);
        return linkToken(provider, userId, connectMode);
    }

    private static LinkTokenResponse linkToken(
            DataProvider provider, UUID userId, ConnectMode mode) {
        try {
            return new LinkTokenResponse(provider.startConnect(userId, mode));
        } catch (ProviderException e) {
            throw connectFailure(e);
        }
    }

    /**
     * Finishes linking: refuses a login that's already linked (before exchanging, so no second
     * connection is created), stores the credential encrypted, brings in the accounts, and queues
     * the first full sync for the transactions.
     */
    public LinkedConnectionResponse exchange(UUID userId, ExchangeRequest request) {
        DataProvider provider = requirePlaid();
        if (DuplicateItemCheck.isDuplicate(
                request.institutionId(), request.accounts(), linkedAccounts(userId))) {
            throw new ApiException(
                    ErrorCode.DUPLICATE_CONNECTION, "This bank login is already connected.");
        }
        NewConnection created;
        try {
            created = provider.completeConnect(request.publicToken());
        } catch (ProviderException e) {
            throw connectFailure(e);
        }
        UUID id =
                connections.insert(
                        userId,
                        provider.id(),
                        created.externalId(),
                        created.institutionId() != null
                                ? created.institutionId()
                                : request.institutionId(),
                        created.institutionName(),
                        created.institutionLogo(),
                        cipher.encrypt(created.credential().secret()));
        // Queued before the import, so even an unexpected failure there leaves the new connection
        // with a sync to run rather than an orphan a retried Link would duplicate.
        jobs.enqueue(userId, id, clock.instant());
        ImportResult imported = syncer.importAccounts(userId, id);
        return new LinkedConnectionResponse(
                ConnectionResponse.of(find(userId, id)),
                accountService.listByConnection(householdOf(userId), userId, id),
                imported.skipped());
    }

    /**
     * After the owner went through Link again: syncs now and reports the status that results, which
     * may still be {@code needs_reconnect}.
     */
    public ConnectionResponse reconnected(UUID userId, UUID connectionId) {
        find(userId, connectionId);
        if (syncer.sync(userId, connectionId) == SyncOutcome.SYNCED) {
            connections.setNewAccountsAvailable(userId, connectionId, false);
            // Plaid's "reconnect before" warning ends only with a reconnect through Link; routine
            // syncs keep succeeding right up to the cutoff, so they leave it alone.
            connections.setDisconnectAt(userId, connectionId, null);
        }
        return ConnectionResponse.of(find(userId, connectionId));
    }

    /**
     * Ends the connection at the provider first; if the provider can't be reached, nothing changes
     * here. A permanent refusal doesn't stop the removal. Then the connection is marked removed (it
     * still counts toward the item limit) and every account on it becomes manual, keeping its
     * balance and history. With {@link DisconnectAccounts#CLOSE} the open ones are also closed
     * today, in the owner's time zone. With {@link DisconnectAccounts#DELETE} each account is
     * deleted permanently instead (tombstoned, its months recomputed), in the same transaction that
     * holds the connection lock.
     */
    public void disconnect(UUID userId, UUID connectionId, DisconnectAccounts mode) {
        Connection connection = find(userId, connectionId);
        DataProvider provider = requireProvider(connection.provider());
        try {
            provider.disconnect(credential(connection));
        } catch (ProviderException e) {
            // Only "try again later" stops the removal. Any other refusal is permanent (access
            // revoked, token rejected), so retrying would never succeed and the owner could never
            // remove the connection; it's removed here anyway.
            if (e.kind() == ProviderException.Kind.UNAVAILABLE) {
                throw new ApiException(ErrorCode.PROVIDER_UNAVAILABLE, unavailableDetail());
            }
        }
        LocalDate today = LocalDate.now(clock.withZone(users.timeZone(userId)));
        transaction.executeWithoutResult(
                tx -> {
                    // Waits for a running sync of this connection to finish first.
                    boolean stillThere =
                            connections
                                    .lockForSync(userId, connectionId)
                                    .filter(c -> !REMOVED.equals(c.status()))
                                    .isPresent();
                    if (!stillThere) {
                        return;
                    }
                    connections.setStatus(userId, connectionId, REMOVED);
                    // The accounts below change (and may close), so the rank is worked out
                    // again once this commits.
                    UUID householdId = householdOf(userId);
                    events.publishEvent(new AccountsChanged(householdId));
                    for (Account account :
                            accounts.findByConnection(householdId, userId, connectionId)) {
                        if (mode == DisconnectAccounts.DELETE) {
                            // Joins this transaction; the connection row is already locked above.
                            accountService.deleteHoldingConnectionLock(
                                    householdId, userId, account.id());
                            continue;
                        }
                        LocalDate closedOn =
                                account.closedOn() != null
                                        ? account.closedOn()
                                        : mode == DisconnectAccounts.CLOSE ? today : null;
                        accounts.convertToManual(householdId, account.id());
                        if (closedOn != null) {
                            accounts.setClosedOn(householdId, account.id(), closedOn);
                        }
                    }
                });
    }

    /** Open linked accounts on connections that aren't removed, with their institution. */
    private List<LinkedAccountRef> linkedAccounts(UUID userId) {
        Map<UUID, Connection> live =
                connections.findAll(userId).stream()
                        .filter(c -> !REMOVED.equals(c.status()))
                        .collect(Collectors.toMap(Connection::id, Function.identity()));
        return accounts.findAll(householdOf(userId), userId).stream()
                .filter(a -> a.source() == AccountSource.PROVIDER && a.closedOn() == null)
                .filter(a -> live.containsKey(a.connectionId()))
                .map(
                        a ->
                                new LinkedAccountRef(
                                        live.get(a.connectionId()).institutionId(),
                                        a.name(),
                                        a.mask()))
                .toList();
    }

    /** The bank's logo as PNG bytes; not found when the connection has none. */
    public byte[] logo(UUID userId, UUID connectionId) {
        return connections
                .logo(userId, connectionId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Logo not found."));
    }

    /** A removed connection is gone as far as the owner is concerned. */
    private Connection find(UUID userId, UUID connectionId) {
        return connections
                .findById(userId, connectionId)
                .filter(c -> !REMOVED.equals(c.status()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Connection not found."));
    }

    private ProviderCredential credential(Connection connection) {
        return new ProviderCredential(cipher.decrypt(connection.encryptedCredential()));
    }

    private DataProvider requirePlaid() {
        return requireProvider(PLAID);
    }

    private DataProvider requireProvider(String id) {
        DataProvider provider = provider(id);
        if (provider == null) {
            throw new ApiException(
                    ErrorCode.PROVIDER_NOT_CONFIGURED,
                    "Bank linking is not set up on this server.");
        }
        return provider;
    }

    private DataProvider provider(String id) {
        return providers.orderedStream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
    }

    private static ApiException connectFailure(ProviderException e) {
        if (e.kind() == ProviderException.Kind.UNAVAILABLE) {
            return new ApiException(ErrorCode.PROVIDER_UNAVAILABLE, unavailableDetail());
        }
        return new ApiException(
                ErrorCode.LINK_FAILED, "The bank connection couldn't be completed. Try again.");
    }

    private static String unavailableDetail() {
        return "The bank connection service couldn't be reached. Try again in a few minutes.";
    }

    /**
     * The person's current household, the one their rows are written to (V35's fill trigger).
     * Temporary: sync still works per person until its own household task.
     */
    private UUID householdOf(UUID userId) {
        return users.currentHouseholdId(userId).orElseThrow();
    }
}
