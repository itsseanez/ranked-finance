package com.rankedfinance.sync;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.AccountService;
import com.rankedfinance.accounts.AccountSource;
import com.rankedfinance.accounts.AccountsChanged;
import com.rankedfinance.common.HouseholdSwitch;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.sync.plaid.PlaidProperties;
import com.rankedfinance.user.HouseholdRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Linking, repairing, and removing bank connections. Provider calls happen outside any database
 * transaction, and a failed one changes nothing. Provider error messages never reach a problem
 * detail; each failure becomes one of our own codes.
 *
 * <p>Connections belong to the household. Each method takes the household and the person asking
 * (the viewer): a person sees the connections they linked and any with a shared account on it, so a
 * bank whose accounts are all someone else's private ones answers 404, as for one that doesn't
 * exist.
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
    private final HouseholdRepository households;
    private final HouseholdWriteLock writeLock;
    private final HouseholdSwitch householdSwitch;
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
            HouseholdRepository households,
            HouseholdWriteLock writeLock,
            HouseholdSwitch householdSwitch,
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
        this.households = households;
        this.writeLock = writeLock;
        this.householdSwitch = householdSwitch;
        this.providers = providers;
        this.plaid = plaid;
        this.transaction = new TransactionTemplate(transactionManager);
        this.events = events;
        this.clock = clock;
    }

    /**
     * The connections the viewer sees. {@code itemsUsed} counts only those (removed ones included),
     * so a bank the viewer can't see isn't revealed by the number; the limit check in {@link
     * #newLinkToken} still counts every connection on the server.
     */
    public ConnectionsResponse list(UUID householdId, UUID viewerId) {
        boolean configured = provider(PLAID) != null;
        List<Connection> seen = connections.findVisible(householdId, viewerId);
        List<ConnectionResponse> visible =
                seen.stream()
                        .filter(c -> !REMOVED.equals(c.status()))
                        .map(ConnectionResponse::of)
                        .toList();
        int used = (int) seen.stream().filter(c -> PLAID.equals(c.provider())).count();
        return new ConnectionsResponse(
                configured, configured ? plaid.itemLimit() : null, used, visible);
    }

    /**
     * A token for linking a new bank, refused once the server's lifetime item limit is used up
     * (every household's connections count). {@code userId} is who links it, which Plaid asks for.
     */
    public LinkTokenResponse newLinkToken(UUID userId) {
        DataProvider provider = requirePlaid();
        Integer limit = plaid.itemLimit();
        if (limit != null && connections.countAll(PLAID) >= limit) {
            throw new ApiException(
                    ErrorCode.CONNECTION_LIMIT_REACHED,
                    "This server has used all " + limit + " of its bank connections.");
        }
        return linkToken(provider, userId, new ConnectMode.New());
    }

    /**
     * A token for repairing a login ({@code reconnect}, anyone who sees the bank) or picking more
     * accounts ({@code add_accounts}). The accounts added are the linker's, so only the person who
     * linked the bank may add them or change who sees them (403 for anyone else). A visibility
     * given with add_accounts is stored once the token is issued, so an abandoned Link changes
     * nothing; none keeps the current choice.
     */
    public LinkTokenResponse linkToken(
            UUID householdId, UUID viewerId, UUID connectionId, LinkTokenRequest request) {
        Connection connection = find(householdId, viewerId, connectionId);
        String mode = request == null ? null : request.mode();
        if (!"reconnect".equals(mode) && !"add_accounts".equals(mode)) {
            throw ApiException.invalidField("mode", "Use reconnect or add_accounts.");
        }
        boolean adding = "add_accounts".equals(mode);
        String visibility = null;
        if (adding) {
            if (!viewerId.equals(connection.linkedByUserId())) {
                throw new ApiException(
                        ErrorCode.FORBIDDEN,
                        "Only the person who linked this bank can add accounts from it.");
            }
            visibility =
                    request.visibility() == null ? null : parseVisibility(request.visibility());
        }
        DataProvider provider = requireProvider(connection.provider());
        ProviderCredential credential = credential(connection);
        ConnectMode connectMode =
                adding
                        ? new ConnectMode.AddAccounts(credential)
                        : new ConnectMode.Reconnect(credential);
        LinkTokenResponse token = linkToken(provider, viewerId, connectMode);
        if (visibility != null) {
            connections.setDefaultVisibility(householdId, connectionId, visibility);
        }
        return token;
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
     * the first full sync for the transactions. The connection is the household's; its accounts are
     * the viewer's, with the visibility they chose.
     */
    public LinkedConnectionResponse exchange(
            UUID householdId, UUID viewerId, ExchangeRequest request) {
        String visibility = parseVisibility(request.visibility());
        DataProvider provider = requirePlaid();
        if (DuplicateItemCheck.isDuplicate(
                request.institutionId(),
                request.accounts(),
                linkedAccounts(householdId, viewerId))) {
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
                        householdId,
                        viewerId,
                        provider.id(),
                        created.externalId(),
                        created.institutionId() != null
                                ? created.institutionId()
                                : request.institutionId(),
                        created.institutionName(),
                        created.institutionLogo(),
                        cipher.encrypt(created.credential().secret()),
                        visibility);
        // Queued before the import, so even an unexpected failure there leaves the new connection
        // with a sync to run rather than an orphan a retried Link would duplicate.
        jobs.enqueue(householdId, id, clock.instant());
        ImportResult imported = syncer.importAccounts(householdId, id);
        return new LinkedConnectionResponse(
                ConnectionResponse.of(find(householdId, viewerId, id)),
                accountService.listByConnection(householdId, viewerId, id),
                imported.skipped());
    }

    /**
     * After someone went through Link again: syncs now and reports the status that results, which
     * may still be {@code needs_reconnect}.
     */
    public ConnectionResponse reconnected(UUID householdId, UUID viewerId, UUID connectionId) {
        find(householdId, viewerId, connectionId);
        if (syncer.sync(householdId, connectionId) == SyncOutcome.SYNCED) {
            connections.setNewAccountsAvailable(householdId, connectionId, false);
            // Plaid's "reconnect before" warning ends only with a reconnect through Link; routine
            // syncs keep succeeding right up to the cutoff, so they leave it alone.
            connections.setDisconnectAt(householdId, connectionId, null);
        }
        return ConnectionResponse.of(find(householdId, viewerId, connectionId));
    }

    /**
     * Ends the connection at the provider first; if the provider can't be reached, nothing changes
     * here. A permanent refusal doesn't stop the removal. Then the connection is marked removed (it
     * still counts toward the item limit) and every account on it becomes manual, keeping its
     * balance and history. With {@link DisconnectAccounts#CLOSE} the open ones are also closed
     * today, in the household's time zone. With {@link DisconnectAccounts#DELETE} each account the
     * viewer sees is deleted permanently instead (tombstoned, its months recomputed), in the same
     * transaction that holds the connection lock. Someone else's private account on it is only ever
     * kept as manual: deleting a private account is its owner's call. So is an account moved to
     * another household (AccountMove): it becomes manual there, whatever the mode, keeping its
     * history and balance (see {@link #keepMovedAccountsAsManual}).
     *
     * <p>Only the person who linked the bank, or a household admin, may remove it (403 for anyone
     * else).
     */
    public void disconnect(
            UUID householdId,
            UUID viewerId,
            boolean viewerIsAdmin,
            UUID connectionId,
            DisconnectAccounts mode) {
        Connection connection = find(householdId, viewerId, connectionId);
        if (!viewerIsAdmin && !viewerId.equals(connection.linkedByUserId())) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    "Only the person who linked this bank, or an admin, can remove it.");
        }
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
        LocalDate today = LocalDate.now(clock.withZone(households.timeZone(householdId)));
        transaction.executeWithoutResult(
                tx -> {
                    // Waits for a running sync of this connection to finish first.
                    boolean stillThere =
                            connections
                                    .lockForSync(householdId, connectionId)
                                    .filter(c -> !REMOVED.equals(c.status()))
                                    .isPresent();
                    if (!stillThere) {
                        return;
                    }
                    // Then every household holding its accounts, in id order, as a sync of it
                    // locks them.
                    List<UUID> homes =
                            new ArrayList<>(accounts.connectionAccountHouseholds(connectionId));
                    homes.add(householdId);
                    writeLock.lockAll(homes);
                    connections.setStatus(householdId, connectionId, REMOVED);
                    // The accounts below change (and may close), so the rank is worked out
                    // again once this commits.
                    events.publishEvent(new AccountsChanged(householdId));
                    // Every account on it, private ones included: none may stay linked to a
                    // removed connection.
                    for (Account account :
                            accounts.findOnConnectionForJob(householdId, connectionId)) {
                        boolean seen =
                                !account.isPrivate() || viewerId.equals(account.ownerUserId());
                        if (mode == DisconnectAccounts.DELETE && seen) {
                            // Joins this transaction; the connection row is already locked above.
                            accountService.deleteHoldingConnectionLock(
                                    householdId, viewerId, account.id());
                            continue;
                        }
                        LocalDate closedOn =
                                account.closedOn() != null
                                        ? account.closedOn()
                                        : mode == DisconnectAccounts.CLOSE && seen ? today : null;
                        accounts.convertToManual(householdId, account.id());
                        if (closedOn != null) {
                            accounts.setClosedOn(householdId, account.id(), closedOn);
                        }
                    }
                    keepMovedAccountsAsManual(householdId, connectionId);
                });
    }

    /**
     * Detaches the connection's accounts that were moved to other households (AccountMove): each
     * becomes a hand-entered account in its household, keeping its balance, history, and closed
     * date, and that household re-evaluates today's rank after commit. For a connection that is
     * going away: removed, or deleted with its household. Its own household's accounts are the
     * caller's to handle.
     *
     * <p>Contract: it joins the caller's transaction ({@code Propagation.MANDATORY}), and the
     * caller has already locked the connection the way a sync does, when it may still sync. It
     * takes the other households' write locks itself (re-entrant; the caller takes them first, in
     * id order with its own, when it also holds its household's).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void keepMovedAccountsAsManual(UUID householdId, UUID connectionId) {
        List<UUID> others =
                accounts.connectionAccountHouseholds(connectionId).stream()
                        .filter(h -> !h.equals(householdId))
                        .toList();
        writeLock.lockAll(others);
        for (UUID other : others) {
            // Ids from the database (connection_account_households), as HouseholdSwitch needs.
            householdSwitch.run(
                    other,
                    () -> {
                        for (Account account :
                                accounts.findOnConnectionForJob(other, connectionId)) {
                            accounts.convertToManual(other, account.id());
                            if (account.closedOn() != null) {
                                accounts.setClosedOn(other, account.id(), account.closedOn());
                            }
                        }
                        events.publishEvent(new AccountsChanged(other));
                    });
        }
    }

    /**
     * Open linked accounts the viewer sees, on connections that aren't removed, with their
     * institution. Someone else's private account isn't checked: refusing because of it would
     * reveal it.
     */
    private List<LinkedAccountRef> linkedAccounts(UUID householdId, UUID viewerId) {
        Map<UUID, Connection> live =
                connections.findAll(householdId).stream()
                        .filter(c -> !REMOVED.equals(c.status()))
                        .collect(Collectors.toMap(Connection::id, Function.identity()));
        return accounts.findAll(householdId, viewerId).stream()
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
    public byte[] logo(UUID householdId, UUID viewerId, UUID connectionId) {
        return connections
                .logo(householdId, viewerId, connectionId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Logo not found."));
    }

    /** A removed connection, or one the viewer doesn't see, is not found. */
    private Connection find(UUID householdId, UUID viewerId, UUID connectionId) {
        return connections
                .findVisibleById(householdId, viewerId, connectionId)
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

    /** "shared" when absent; otherwise "shared" or "private", or a 400 on visibility. */
    private static String parseVisibility(String value) {
        if (value == null) {
            return Visibility.SHARED;
        }
        if (!Visibility.isValid(value)) {
            throw ApiException.invalidField("visibility", "Use shared or private.");
        }
        return value;
    }
}
