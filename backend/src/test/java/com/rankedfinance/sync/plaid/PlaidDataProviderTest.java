package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.sync.ConnectMode;
import com.rankedfinance.sync.ProviderAccount;
import com.rankedfinance.sync.ProviderCredential;
import com.rankedfinance.sync.ProviderEvent;
import com.rankedfinance.sync.ProviderException;
import com.rankedfinance.sync.ProviderTransaction;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

class PlaidDataProviderTest {

    private static final String BASE = "https://sandbox.plaid.com";
    private static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");
    private static final ProviderCredential TOKEN =
            new ProviderCredential("access-sandbox-made-up-token");

    private MockRestServiceServer server;
    private ECKey webhookKey;

    @BeforeEach
    void setUp() throws Exception {
        webhookKey = new ECKeyGenerator(Curve.P_256).keyID("kid-1").generate();
    }

    private PlaidDataProvider provider(String redirectUri) {
        return provider(redirectUri, PlaidDataProvider.MAX_SYNC_PAGES);
    }

    private PlaidDataProvider provider(String redirectUri, int maxSyncPages) {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var props =
                new PlaidProperties(
                        "client-id-123",
                        "made-up-secret",
                        "sandbox",
                        false,
                        "https://example.test/api/v1/webhooks/plaid",
                        redirectUri,
                        null);
        VerificationKeys keys =
                kid ->
                        kid.equals("kid-1")
                                ? Optional.of(
                                        new VerificationKeys.VerificationKey(
                                                webhookKey.toPublicJWK(), null))
                                : Optional.empty();
        var verifier = new PlaidWebhookVerifier(keys, Clock.fixed(NOW, ZoneOffset.UTC));
        return new PlaidDataProvider(
                new PlaidClient(builder, props),
                props,
                verifier,
                new PlaidWebhookParser(),
                maxSyncPages);
    }

    private PlaidDataProvider provider() {
        return provider(null);
    }

    private static String fixture(String name) {
        try (InputStream in =
                PlaidDataProviderTest.class.getResourceAsStream("/plaid/" + name + ".json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private ResponseActions expect(String path) {
        return server.expect(requestTo(BASE + path));
    }

    private static ResponseCreator ok(String fixture) {
        return withSuccess(fixture(fixture), MediaType.APPLICATION_JSON);
    }

    private static ResponseCreator plaidError(String fixture) {
        return withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(fixture(fixture));
    }

    // --- transactions ---

    @Test
    void pagesUntilHasMoreIsFalse() {
        var plaid = provider();
        expect("/transactions/sync")
                .andExpect(jsonPath("$.cursor").value("cursor-start"))
                .andExpect(jsonPath("$.count").value(500))
                .andRespond(ok("transactions-sync-page-1"));
        expect("/transactions/sync")
                .andExpect(jsonPath("$.cursor").value("cursor-after-page-1"))
                .andRespond(ok("transactions-sync-page-2"));

        var batch = plaid.syncTransactions(TOKEN, "cursor-start");

        assertThat(batch.added())
                .extracting(ProviderTransaction::providerTransactionId)
                .containsExactly("tx-page1-a", "tx-page1-b", "tx-page2-a");
        assertThat(batch.added().getFirst().amount()).isEqualByComparingTo("-12.34");
        assertThat(batch.removedIds()).containsExactly("tx-gone");
        assertThat(batch.modified()).isEmpty();
        assertThat(batch.nextCursor()).isEqualTo("cursor-after-page-2");
        server.verify();
    }

    @Test
    void firstSyncSendsNoCursor() {
        var plaid = provider();
        expect("/transactions/sync")
                .andExpect(jsonPath("$.cursor").doesNotExist())
                .andRespond(ok("transactions-sync-restarted"));

        var batch = plaid.syncTransactions(TOKEN, null);

        assertThat(batch.nextCursor()).isEqualTo("cursor-after-restart");
        server.verify();
    }

    @Test
    void mutationRestartsFromTheStartingCursor() {
        var plaid = provider();
        expect("/transactions/sync")
                .andExpect(jsonPath("$.cursor").value("cursor-start"))
                .andRespond(ok("transactions-sync-page-1"));
        expect("/transactions/sync")
                .andExpect(jsonPath("$.cursor").value("cursor-after-page-1"))
                .andRespond(plaidError("error-mutation-during-pagination"));
        expect("/transactions/sync")
                .andExpect(jsonPath("$.cursor").value("cursor-start"))
                .andRespond(ok("transactions-sync-restarted"));

        var batch = plaid.syncTransactions(TOKEN, "cursor-start");

        assertThat(batch.added())
                .extracting(ProviderTransaction::providerTransactionId)
                .containsExactly("tx-restarted-a");
        assertThat(batch.nextCursor()).isEqualTo("cursor-after-restart");
        server.verify();
    }

    @Test
    void givesUpAfterThreeRestarts() {
        var plaid = provider();
        // The first try plus three restarts.
        server.expect(times(4), requestTo(BASE + "/transactions/sync"))
                .andExpect(jsonPath("$.cursor").value("cursor-start"))
                .andRespond(plaidError("error-mutation-during-pagination"));

        assertThatThrownBy(() -> plaid.syncTransactions(TOKEN, "cursor-start"))
                .isInstanceOfSatisfying(
                        ProviderException.class,
                        e -> assertThat(e.kind()).isEqualTo(ProviderException.Kind.FAILED));
        server.verify();
    }

    @Test
    void loginRequiredBecomesAProviderError() {
        var plaid = provider();
        expect("/transactions/sync").andRespond(plaidError("error-item-login-required"));

        assertThatThrownBy(() -> plaid.syncTransactions(TOKEN, "cursor-start"))
                .isInstanceOfSatisfying(
                        ProviderException.class,
                        e -> assertThat(e.kind()).isEqualTo(ProviderException.Kind.LOGIN_REQUIRED));
    }

    @Test
    void plaidOutageBecomesUnavailable() {
        var plaid = provider();
        expect("/accounts/get").andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> plaid.listAccounts(TOKEN))
                .isInstanceOfSatisfying(
                        ProviderException.class,
                        e -> assertThat(e.kind()).isEqualTo(ProviderException.Kind.UNAVAILABLE));
    }

    @Test
    void rateLimitIsUnavailable() {
        assertListAccountsFailsWith(
                HttpStatus.TOO_MANY_REQUESTS,
                "RATE_LIMIT_EXCEEDED",
                "TRANSACTIONS_LIMIT",
                ProviderException.Kind.UNAVAILABLE);
    }

    @Test
    void serverErrorWithABodyIsUnavailable() {
        assertListAccountsFailsWith(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "API_ERROR",
                "INTERNAL_SERVER_ERROR",
                ProviderException.Kind.UNAVAILABLE);
    }

    @Test
    void institutionDownIsUnavailable() {
        assertListAccountsFailsWith(
                HttpStatus.BAD_REQUEST,
                "INSTITUTION_ERROR",
                "INSTITUTION_DOWN",
                ProviderException.Kind.UNAVAILABLE);
    }

    private void assertListAccountsFailsWith(
            HttpStatus status, String errorType, String errorCode, ProviderException.Kind kind) {
        var plaid = provider();
        expect("/accounts/get")
                .andRespond(
                        withStatus(status)
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(PlaidErrorResponses.errorBody(errorType, errorCode)));

        assertThatThrownBy(() -> plaid.listAccounts(TOKEN))
                .isInstanceOfSatisfying(
                        ProviderException.class, e -> assertThat(e.kind()).isEqualTo(kind));
    }

    // --- accounts ---

    @Test
    void liabilitiesMergeIntoTheirAccounts() {
        var plaid = provider();
        expect("/accounts/get").andRespond(ok("accounts-get"));
        expect("/liabilities/get").andRespond(ok("liabilities-get"));

        Map<String, ProviderAccount> byId =
                plaid.listAccounts(TOKEN).stream()
                        .collect(Collectors.toMap(ProviderAccount::providerAccountId, a -> a));

        var checking = byId.get("acc-checking");
        assertThat(checking.name()).isEqualTo("Everyday Checking");
        assertThat(checking.rawType()).isEqualTo("depository");
        assertThat(checking.rawSubtype()).isEqualTo("checking");
        assertThat(checking.kind()).isEqualTo(AccountKind.CASH);
        assertThat(checking.kindConfirmed()).isTrue();
        assertThat(checking.mask()).isEqualTo("0042");
        assertThat(checking.currency()).isEqualTo("USD");
        assertThat(checking.currentBalance()).isEqualByComparingTo("1250.41");
        assertThat(checking.currentBalance().scale()).isEqualTo(2);
        assertThat(checking.apr()).isNull();
        assertThat(checking.minimumPayment()).isNull();

        var card = byId.get("acc-card");
        assertThat(card.kind()).isEqualTo(AccountKind.DEBT);
        assertThat(card.currentBalance()).isEqualByComparingTo("410.27");
        assertThat(card.apr()).isEqualByComparingTo("22.990");
        assertThat(card.minimumPayment()).isEqualByComparingTo("25.00");
        assertThat(card.lastStatementBalance()).isEqualByComparingTo("398.12");
        assertThat(card.lastPaymentAmount()).isEqualByComparingTo("150.00");
        assertThat(card.lastStatementInterest()).isEqualByComparingTo("7.81");

        var student = byId.get("acc-student");
        assertThat(student.apr()).isEqualByComparingTo("4.500");
        assertThat(student.minimumPayment()).isEqualByComparingTo("120.33");
        assertThat(student.lastStatementBalance()).isNull();
        server.verify();
    }

    @Test
    void liabilitiesNotSupportedStillListsAccounts() {
        var plaid = provider();
        expect("/accounts/get").andRespond(ok("accounts-get"));
        expect("/liabilities/get").andRespond(plaidError("error-products-not-supported"));

        var accounts = plaid.listAccounts(TOKEN);

        assertThat(accounts).hasSize(3);
        assertThat(accounts).allSatisfy(a -> assertThat(a.apr()).isNull());
        server.verify();
    }

    @Test
    void negativeDebtBalanceIsKept() {
        var plaid = provider();
        expect("/accounts/get").andRespond(ok("accounts-get-overpaid-card"));
        expect("/liabilities/get").andRespond(plaidError("error-products-not-supported"));

        var card = plaid.listAccounts(TOKEN).getFirst();

        assertThat(card.kind()).isEqualTo(AccountKind.DEBT);
        assertThat(card.currentBalance()).isEqualTo(new BigDecimal("-12.50"));
    }

    @Test
    void unofficialCurrencyAccountIsReportedWithItsCode() {
        var plaid = provider();
        expect("/accounts/get").andRespond(ok("accounts-get-unofficial-currency"));
        expect("/liabilities/get").andRespond(plaidError("error-products-not-supported"));

        var wallet = plaid.listAccounts(TOKEN).getFirst();

        assertThat(wallet.currency()).isEqualTo("BTC");
        assertThat(wallet.kind()).isEqualTo(AccountKind.CRYPTO);
    }

    // --- connect ---

    @Test
    void newLinkTokenAsksForTheAgreedProducts() {
        var plaid = provider("https://example.test/plaid/oauth");
        UUID userId = UUID.fromString("00000000-0000-0000-0000-00000000abcd");
        expect("/link/token/create")
                .andExpect(
                        content()
                                .json(
                                        """
                                        {
                                          "client_name": "Ranked Finance",
                                          "language": "en",
                                          "country_codes": ["US", "CA"],
                                          "user": {"client_user_id": "00000000-0000-0000-0000-00000000abcd"},
                                          "products": ["transactions"],
                                          "required_if_supported_products": ["liabilities"],
                                          "additional_consented_products": ["investments"],
                                          "transactions": {"days_requested": 730},
                                          "webhook": "https://example.test/api/v1/webhooks/plaid",
                                          "redirect_uri": "https://example.test/plaid/oauth"
                                        }
                                        """))
                .andExpect(jsonPath("$.access_token").doesNotExist())
                .andExpect(jsonPath("$.update").doesNotExist())
                .andRespond(ok("link-token-create"));

        String linkToken = plaid.startConnect(userId, new ConnectMode.New());

        assertThat(linkToken).isEqualTo("link-sandbox-00000000-1111-2222-3333-444444444444");
        server.verify();
    }

    @Test
    void newLinkTokenLeavesOutAnUnsetRedirectUri() {
        var plaid = provider(null);
        expect("/link/token/create")
                .andExpect(jsonPath("$.redirect_uri").doesNotExist())
                .andRespond(ok("link-token-create"));

        plaid.startConnect(UUID.randomUUID(), new ConnectMode.New());

        server.verify();
    }

    @Test
    void reconnectLinkTokenSendsNoProducts() {
        var plaid = provider();
        expect("/link/token/create")
                .andExpect(jsonPath("$.access_token").value("access-sandbox-made-up-token"))
                .andExpect(jsonPath("$.products").doesNotExist())
                .andExpect(jsonPath("$.required_if_supported_products").doesNotExist())
                .andExpect(jsonPath("$.additional_consented_products").doesNotExist())
                .andExpect(jsonPath("$.transactions").doesNotExist())
                .andExpect(jsonPath("$.update").doesNotExist())
                .andExpect(
                        jsonPath("$.webhook").value("https://example.test/api/v1/webhooks/plaid"))
                .andRespond(ok("link-token-create"));

        plaid.startConnect(UUID.randomUUID(), new ConnectMode.Reconnect(TOKEN));

        server.verify();
    }

    @Test
    void addAccountsLinkTokenEnablesAccountSelection() {
        var plaid = provider();
        expect("/link/token/create")
                .andExpect(jsonPath("$.access_token").value("access-sandbox-made-up-token"))
                .andExpect(jsonPath("$.update.account_selection_enabled").value(true))
                .andExpect(jsonPath("$.products").doesNotExist())
                .andRespond(ok("link-token-create"));

        plaid.startConnect(UUID.randomUUID(), new ConnectMode.AddAccounts(TOKEN));

        server.verify();
    }

    @Test
    void completeConnectExchangesAndLooksUpTheInstitution() {
        var plaid = provider();
        expect("/item/public_token/exchange")
                .andExpect(jsonPath("$.public_token").value("public-sandbox-made-up"))
                .andRespond(ok("public-token-exchange"));
        expect("/item/get")
                .andExpect(jsonPath("$.access_token").value("access-sandbox-made-up-token"))
                .andRespond(ok("item-get"));
        expect("/institutions/get_by_id")
                .andExpect(jsonPath("$.institution_id").value("ins_109508"))
                .andRespond(ok("institutions-get-by-id"));

        var connection = plaid.completeConnect("public-sandbox-made-up");

        assertThat(connection.externalId()).isEqualTo("item-made-up-1");
        assertThat(connection.institutionId()).isEqualTo("ins_109508");
        assertThat(connection.institutionName()).isEqualTo("First Platypus Bank");
        assertThat(connection.credential().secret()).isEqualTo("access-sandbox-made-up-token");
        assertThat(connection.credential().toString())
                .doesNotContain("access-sandbox-made-up-token");
        server.verify();
    }

    @Test
    void connectionKeepsItsTokenWhenTheItemLookupFails() {
        var plaid = provider();
        expect("/item/public_token/exchange").andRespond(ok("public-token-exchange"));
        expect("/item/get").andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        var connection = plaid.completeConnect("public-sandbox-made-up");

        assertThat(connection.externalId()).isEqualTo("item-made-up-1");
        assertThat(connection.credential().secret()).isEqualTo("access-sandbox-made-up-token");
        assertThat(connection.institutionId()).isNull();
        assertThat(connection.institutionName()).isNull();
        server.verify();
    }

    @Test
    void connectionKeepsTheInstitutionIdWhenTheNameLookupFails() {
        var plaid = provider();
        expect("/item/public_token/exchange").andRespond(ok("public-token-exchange"));
        expect("/item/get").andRespond(ok("item-get"));
        expect("/institutions/get_by_id").andRespond(plaidError("error-item-not-found"));

        var connection = plaid.completeConnect("public-sandbox-made-up");

        assertThat(connection.credential().secret()).isEqualTo("access-sandbox-made-up-token");
        assertThat(connection.institutionId()).isEqualTo("ins_109508");
        assertThat(connection.institutionName()).isNull();
        server.verify();
    }

    @Test
    void completeConnectCarriesTheBanksLogo() {
        var plaid = provider();
        expect("/item/public_token/exchange").andRespond(ok("public-token-exchange"));
        expect("/item/get").andRespond(ok("item-get"));
        expect("/institutions/get_by_id")
                .andExpect(jsonPath("$.options.include_optional_metadata").value(true))
                .andRespond(ok("institutions-get-by-id-logo"));

        var connection = plaid.completeConnect("public-sandbox-made-up");

        // The PNG signature: 0x89 'P' 'N' 'G'.
        assertThat(connection.institutionLogo())
                .startsWith(new byte[] {(byte) 0x89, 'P', 'N', 'G'});
        server.verify();
    }

    @Test
    void aBankWithNoLogoHasNone() {
        var plaid = provider();
        expect("/item/public_token/exchange").andRespond(ok("public-token-exchange"));
        expect("/item/get").andRespond(ok("item-get"));
        expect("/institutions/get_by_id").andRespond(ok("institutions-get-by-id"));

        assertThat(plaid.completeConnect("public-sandbox-made-up").institutionLogo()).isNull();
    }

    @Test
    void aLogoThatIsNotAPngIsDropped() {
        var plaid = provider();
        expect("/item/public_token/exchange").andRespond(ok("public-token-exchange"));
        expect("/item/get").andRespond(ok("item-get"));
        expect("/institutions/get_by_id").andRespond(ok("institutions-get-by-id-bad-logo"));

        var connection = plaid.completeConnect("public-sandbox-made-up");

        assertThat(connection.institutionLogo()).isNull();
        assertThat(connection.institutionName()).isEqualTo("First Platypus Bank");
    }

    @Test
    void endlessPaginationIsStopped() {
        var plaid = provider(null, 1);
        // Page 1 says has_more; a second page would exceed the cap of 1.
        expect("/transactions/sync").andRespond(ok("transactions-sync-page-1"));

        assertThatThrownBy(() -> plaid.syncTransactions(TOKEN, "cursor-start"))
                .isInstanceOfSatisfying(
                        ProviderException.class,
                        e -> assertThat(e.kind()).isEqualTo(ProviderException.Kind.FAILED));
        server.verify();
    }

    // --- item ---

    @Test
    void removingAnItemThatIsAlreadyGoneSucceeds() {
        var plaid = provider();
        expect("/item/remove").andRespond(plaidError("error-item-not-found"));

        plaid.disconnect(TOKEN);

        server.verify();
    }

    @Test
    void lastSuccessfulUpdateComesFromItemStatus() {
        var plaid = provider();
        expect("/item/get").andRespond(ok("item-get"));

        assertThat(plaid.lastSuccessfulUpdate(TOKEN))
                .isEqualTo(Instant.parse("2026-12-04T09:30:00Z"));
    }

    @Test
    void providerIdIsPlaid() {
        assertThat(provider().id()).isEqualTo("plaid");
    }

    // --- webhooks ---

    private static final byte[] WEBHOOK =
            ("{\"webhook_type\":\"TRANSACTIONS\",\"webhook_code\":\"SYNC_UPDATES_AVAILABLE\","
                            + "\"item_id\":\"item-made-up-1\"}")
                    .getBytes(StandardCharsets.UTF_8);

    private String sign(byte[] body) throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        var jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("kid-1").build(),
                        new JWTClaimsSet.Builder()
                                .issueTime(Date.from(NOW))
                                .claim("request_body_sha256", hash)
                                .build());
        jwt.sign(new ECDSASigner(webhookKey));
        return jwt.serialize();
    }

    @Test
    void signedWebhookIsParsedWhateverTheHeaderCase() throws Exception {
        var plaid = provider();

        var event = plaid.parseWebhook(WEBHOOK, Map.of("plaid-verification", sign(WEBHOOK)));

        assertThat(event).contains(new ProviderEvent.SyncAvailable("item-made-up-1"));
    }

    @Test
    void unsignedWebhookIsRejected() throws Exception {
        var plaid = provider();
        byte[] other = "{\"webhook_type\":\"ITEM\"}".getBytes(StandardCharsets.UTF_8);

        assertThat(plaid.parseWebhook(WEBHOOK, Map.of())).isEmpty();
        assertThat(plaid.parseWebhook(WEBHOOK, Map.of("Plaid-Verification", sign(other))))
                .isEmpty();
    }
}
