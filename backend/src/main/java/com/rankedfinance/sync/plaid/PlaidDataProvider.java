package com.rankedfinance.sync.plaid;

import com.rankedfinance.sync.ConnectMode;
import com.rankedfinance.sync.DataProvider;
import com.rankedfinance.sync.NewConnection;
import com.rankedfinance.sync.ProviderAccount;
import com.rankedfinance.sync.ProviderCredential;
import com.rankedfinance.sync.ProviderEvent;
import com.rankedfinance.sync.ProviderException;
import com.rankedfinance.sync.ProviderTransaction;
import com.rankedfinance.sync.TransactionBatch;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Plaid behind the {@link DataProvider} interface. Plaid's exceptions are mapped to {@link
 * ProviderException} here and never leave this class. Tokens, the secret, and item ids are never
 * logged.
 */
class PlaidDataProvider implements DataProvider {

    static final String ID = "plaid";
    static final int SYNC_PAGE_SIZE = 500;
    static final int MAX_SYNC_RESTARTS = 3;

    /**
     * 500,000 rows; a run that long means Plaid keeps saying has_more, so stop rather than loop.
     */
    static final int MAX_SYNC_PAGES = 1_000;

    private static final List<String> COUNTRY_CODES = List.of("US", "CA");
    private static final Set<String> REVOKED_CODES =
            Set.of("USER_PERMISSION_REVOKED", "USER_ACCOUNT_REVOKED", "ACCESS_NOT_GRANTED");
    private static final Set<String> TEMPORARY_ERROR_TYPES =
            Set.of("RATE_LIMIT_EXCEEDED", "API_ERROR", "INSTITUTION_ERROR");
    private static final Set<String> NO_LIABILITIES_CODES =
            Set.of("PRODUCTS_NOT_SUPPORTED", "NO_LIABILITY_ACCOUNTS");
    private static final String MUTATION_DURING_PAGINATION =
            "TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION";

    private final PlaidClient client;
    private final PlaidProperties props;
    private final PlaidWebhookVerifier verifier;
    private final PlaidWebhookParser parser;
    private final int maxSyncPages;

    PlaidDataProvider(
            PlaidClient client,
            PlaidProperties props,
            PlaidWebhookVerifier verifier,
            PlaidWebhookParser parser) {
        this(client, props, verifier, parser, MAX_SYNC_PAGES);
    }

    /** Tests pass a small {@code maxSyncPages}. */
    PlaidDataProvider(
            PlaidClient client,
            PlaidProperties props,
            PlaidWebhookVerifier verifier,
            PlaidWebhookParser parser,
            int maxSyncPages) {
        this.maxSyncPages = maxSyncPages;
        this.client = client;
        this.props = props;
        this.verifier = verifier;
        this.parser = parser;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String startConnect(UUID userId, ConnectMode mode) {
        PlaidJson.LinkTokenCreateRequest request =
                switch (mode) {
                    case ConnectMode.New n ->
                            linkRequest(
                                    userId,
                                    List.of("transactions"),
                                    List.of("liabilities"),
                                    List.of("investments"),
                                    new PlaidJson.LinkTransactions(730),
                                    null,
                                    null);
                    case ConnectMode.Reconnect r ->
                            linkRequest(
                                    userId, null, null, null, null, r.credential().secret(), null);
                    case ConnectMode.AddAccounts a ->
                            linkRequest(
                                    userId,
                                    null,
                                    null,
                                    null,
                                    null,
                                    a.credential().secret(),
                                    new PlaidJson.LinkUpdate(true));
                };
        return call(() -> client.linkTokenCreate(request)).linkToken();
    }

    private PlaidJson.LinkTokenCreateRequest linkRequest(
            UUID userId,
            List<String> products,
            List<String> requiredIfSupported,
            List<String> additionalConsented,
            PlaidJson.LinkTransactions transactions,
            String accessToken,
            PlaidJson.LinkUpdate update) {
        String redirectUri = blankToNull(props.redirectUri());
        return new PlaidJson.LinkTokenCreateRequest(
                "Ranked Finance",
                "en",
                COUNTRY_CODES,
                new PlaidJson.LinkUser(userId.toString()),
                products,
                requiredIfSupported,
                additionalConsented,
                transactions,
                props.webhookUrl(),
                redirectUri,
                accessToken,
                update);
    }

    @Override
    public NewConnection completeConnect(String oneTimeCode) {
        var exchange = call(() -> client.publicTokenExchange(oneTimeCode));
        // The exchange created a live, billed item. From here on nothing may throw, or the token
        // would be lost and the item could never be removed; the institution is a nice-to-have.
        String institutionId = null;
        String institutionName = null;
        byte[] institutionLogo = null;
        try {
            var item = client.itemGet(exchange.accessToken()).item();
            institutionId = item == null ? null : item.institutionId();
            if (institutionId != null) {
                var institution = client.institutionsGetById(institutionId).institution();
                institutionName = institution == null ? null : institution.name();
                institutionLogo =
                        institution == null ? null : InstitutionLogo.decode(institution.logo());
            }
        } catch (PlaidApiException | PlaidUnavailableException e) {
            // Keep whatever was found; the connection works without the institution's name.
        }
        return new NewConnection(
                exchange.itemId(),
                institutionId,
                institutionName,
                institutionLogo,
                new ProviderCredential(exchange.accessToken()));
    }

    @Override
    public void disconnect(ProviderCredential credential) {
        try {
            call(() -> client.itemRemove(credential.secret()));
        } catch (ProviderException e) {
            // A retried disconnect finds the item already gone; that's the goal.
            if (e.kind() != ProviderException.Kind.NOT_FOUND) {
                throw e;
            }
        }
    }

    @Override
    public List<ProviderAccount> listAccounts(ProviderCredential credential) {
        var accounts = call(() -> client.accountsGet(credential.secret())).accounts();
        Map<String, PlaidLiabilities.DebtTerms> terms = liabilityTerms(credential);
        List<ProviderAccount> result = new ArrayList<>();
        for (var account : accounts == null ? List.<PlaidJson.Account>of() : accounts) {
            result.add(toProvider(account, terms.get(account.accountId())));
        }
        return result;
    }

    /** Institutions without liabilities (or without debts) just give no terms. */
    private Map<String, PlaidLiabilities.DebtTerms> liabilityTerms(ProviderCredential credential) {
        PlaidJson.LiabilitiesResponse response;
        try {
            response = client.liabilitiesGet(credential.secret());
        } catch (PlaidApiException e) {
            if (e.errorCode() != null && NO_LIABILITIES_CODES.contains(e.errorCode())) {
                return Map.of();
            }
            throw map(e);
        } catch (PlaidUnavailableException e) {
            throw map(e);
        }
        return PlaidLiabilities.terms(response);
    }

    private static ProviderAccount toProvider(
            PlaidJson.Account account, PlaidLiabilities.DebtTerms terms) {
        var balances = account.balances();
        String currency =
                balances == null
                        ? null
                        : balances.isoCurrencyCode() != null
                                ? balances.isoCurrencyCode()
                                : balances.unofficialCurrencyCode();
        var kind = PlaidAccountKinds.map(account.type(), account.subtype());
        return new ProviderAccount(
                account.accountId(),
                account.name(),
                account.type(),
                account.subtype(),
                kind.kind(),
                kind.confirmed(),
                PlaidMasks.normalize(account.mask()),
                currency,
                balances == null ? null : PlaidMoney.cents(balances.current()),
                terms == null ? null : terms.apr(),
                terms == null ? null : terms.minimumPayment(),
                terms == null ? null : terms.lastStatementBalance(),
                terms == null ? null : terms.lastPaymentAmount(),
                terms == null ? null : terms.lastStatementInterest());
    }

    @Override
    public TransactionBatch syncTransactions(ProviderCredential credential, String cursorOrNull) {
        for (int restarts = 0; ; restarts++) {
            try {
                return syncRun(credential.secret(), cursorOrNull);
            } catch (PlaidApiException e) {
                if (!MUTATION_DURING_PAGINATION.equals(e.errorCode())) {
                    throw map(e);
                }
                // Plaid's data changed mid-run: drop the pages so far and start over.
                if (restarts == MAX_SYNC_RESTARTS) {
                    throw new ProviderException(ProviderException.Kind.FAILED, e);
                }
            } catch (PlaidUnavailableException e) {
                throw map(e);
            }
        }
    }

    /** Every page from {@code cursor} until {@code has_more} is false. */
    private TransactionBatch syncRun(String accessToken, String cursor) {
        List<ProviderTransaction> added = new ArrayList<>();
        List<ProviderTransaction> modified = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        String next = cursor;
        PlaidJson.TransactionsSyncResponse page;
        int pages = 0;
        do {
            if (++pages > maxSyncPages) {
                throw new ProviderException(ProviderException.Kind.FAILED);
            }
            page = client.transactionsSync(accessToken, next, SYNC_PAGE_SIZE);
            orEmpty(page.added()).forEach(t -> added.add(PlaidTransactions.toProvider(t)));
            orEmpty(page.modified()).forEach(t -> modified.add(PlaidTransactions.toProvider(t)));
            orEmpty(page.removed()).forEach(r -> removed.add(r.transactionId()));
            next = page.nextCursor();
        } while (page.hasMore());
        return new TransactionBatch(added, modified, removed, next);
    }

    @Override
    public Instant lastSuccessfulUpdate(ProviderCredential credential) {
        var status = call(() -> client.itemGet(credential.secret())).status();
        String when =
                status == null || status.transactions() == null
                        ? null
                        : status.transactions().lastSuccessfulUpdate();
        if (when == null) {
            return null;
        }
        try {
            return Instant.parse(when);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    @Override
    public Optional<ProviderEvent> parseWebhook(byte[] rawBody, Map<String, String> headers) {
        String signature =
                headers.entrySet().stream()
                        .filter(h -> "Plaid-Verification".equalsIgnoreCase(h.getKey()))
                        .map(Map.Entry::getValue)
                        .findFirst()
                        .orElse(null);
        if (!verifier.verify(rawBody, signature)) {
            return Optional.empty();
        }
        return Optional.of(parser.parse(rawBody));
    }

    private static <T> T call(Supplier<T> plaidCall) {
        try {
            return plaidCall.get();
        } catch (PlaidApiException | PlaidUnavailableException e) {
            throw map(e);
        }
    }

    private static ProviderException map(RuntimeException e) {
        if (e instanceof PlaidUnavailableException) {
            return new ProviderException(ProviderException.Kind.UNAVAILABLE, e);
        }
        PlaidApiException api = e instanceof PlaidApiException a ? a : null;
        String code = api != null ? api.errorCode() : null;
        ProviderException.Kind kind;
        if (api != null && isTemporary(api)) {
            kind = ProviderException.Kind.UNAVAILABLE;
        } else if (code == null) {
            kind = ProviderException.Kind.FAILED;
        } else if ("ITEM_LOGIN_REQUIRED".equals(code)) {
            kind = ProviderException.Kind.LOGIN_REQUIRED;
        } else if (REVOKED_CODES.contains(code)) {
            kind = ProviderException.Kind.REVOKED;
        } else if ("ITEM_NOT_FOUND".equals(code)) {
            kind = ProviderException.Kind.NOT_FOUND;
        } else {
            kind = ProviderException.Kind.FAILED;
        }
        return new ProviderException(kind, e);
    }

    // Rate limits, Plaid's own failures, and a bank that's down pass on their own; callers retry
    // them instead of treating the Item as broken.
    private static boolean isTemporary(PlaidApiException e) {
        return e.status() == 429
                || e.status() >= 500
                || (e.errorType() != null && TEMPORARY_ERROR_TYPES.contains(e.errorType()));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
