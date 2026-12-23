package com.rankedfinance.sync;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.AccountSource;
import com.rankedfinance.accounts.NewLinkedAccount;
import com.rankedfinance.sync.plaid.PlaidErrorResponses;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

// The unconfigured case needs a context without the fake: ConnectionUnconfiguredTest.
// The clock is frozen at 2026-11-28T04:30Z and the owner lives in Los Angeles, so "today" is
// 2026-11-27. The key is 32 bytes of 0x01: a test-only value, never a real one.
@SpringBootTest(
        properties = {
            "app.encryption.key=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
            "app.plaid.item-limit=2"
        })
@AutoConfigureMockMvc
@Import({
    TestcontainersConfiguration.class,
    FixedClock.class,
    ConnectionControllerTest.Config.class
})
class ConnectionControllerTest {

    static final String SECRET = "access-sandbox-stored-secret";

    @TestConfiguration
    static class Config {
        @Bean
        FakeDataProvider fakeDataProvider() {
            return new FakeDataProvider();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired FakeDataProvider fake;
    @Autowired ConnectionRepository connections;
    @Autowired AccountRepository accounts;
    @Autowired ConnectionSyncer syncer;
    @Autowired TokenCipher cipher;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    UUID ownerId;
    UUID household;
    RequestPostProcessor owner;

    @BeforeEach
    void setUp() {
        fake.reset();
        ownerId = TestOwner.create(jdbc);
        users.updateTimeZone(ownerId, "America/Los_Angeles");
        household = TestOwner.householdOf(jdbc, ownerId);
        TestHousehold.enter(household);
        owner = asAdmin(ownerId, TestOwner.EMAIL);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json)
            throws Exception {
        return sendAs(owner, request, json);
    }

    private ResultActions sendAs(
            RequestPostProcessor who, MockHttpServletRequestBuilder request, String json)
            throws Exception {
        return mvc.perform(
                request.with(who)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json));
    }

    private UUID connection(String status) {
        UUID id =
                connections.insert(
                        household,
                        ownerId,
                        "plaid",
                        "item-" + UUID.randomUUID(),
                        "ins_1",
                        "Test Bank",
                        cipher.encrypt(SECRET));
        connections.setStatus(household, id, status);
        return id;
    }

    private UUID linkedAccount(UUID connectionId, String name, String mask) {
        UUID id =
                accounts.insertLinked(
                        household,
                        ownerId,
                        new NewLinkedAccount(
                                connectionId,
                                "acc-" + UUID.randomUUID(),
                                name,
                                "Test Bank",
                                mask,
                                "depository",
                                "checking",
                                AccountKind.CASH,
                                true,
                                "USD",
                                null,
                                null,
                                null,
                                null,
                                null,
                                null));
        accounts.upsertSnapshot(
                household, id, LocalDate.of(2026, 11, 20), new BigDecimal("110.00"));
        return id;
    }

    private Connection reload(UUID id) {
        return connections.findById(household, id).orElseThrow();
    }

    private static ProviderAccount providerAccount(String id, String name, String currency) {
        return new ProviderAccount(
                id,
                name,
                "depository",
                "checking",
                AccountKind.CASH,
                true,
                "0000",
                currency,
                new BigDecimal("110.00"),
                null,
                null,
                null,
                null,
                null);
    }

    private static final String EXCHANGE =
            """
            {"publicToken":"public-sandbox-1","institutionId":"ins_1",
             "accounts":[{"name":"Plaid Checking","mask":"0000"}]}
            """;

    @Test
    void reconnectingAnUnknownConnectionIsNotFound() throws Exception {
        send(post("/api/v1/connections/" + UUID.randomUUID() + "/reconnected"), "")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));

        UUID removed = connection("removed");
        send(post("/api/v1/connections/" + removed + "/reconnected"), "")
                .andExpect(status().isNotFound());
    }

    @Test
    void reconnectNeedsCsrf() throws Exception {
        UUID id = connection("needs_reconnect");

        mvc.perform(post("/api/v1/connections/" + id + "/reconnected").with(owner))
                .andExpect(status().isForbidden());

        assertThat(fake.listAccountsCalls).hasValue(0);
    }

    @Test
    void reconnectReportsStillBrokenAsOk() throws Exception {
        UUID id = connection("needs_reconnect");
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.LOGIN_REQUIRED);

        send(post("/api/v1/connections/" + id + "/reconnected"), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("needs_reconnect"));
    }

    @Test
    void reconnectMarksHealthyOnlyAfterASuccessfulSync() throws Exception {
        UUID id = connection("needs_reconnect");
        connections.setNewAccountsAvailable(household, id, true);
        fake.accounts = List.of(providerAccount("acc-1", "Plaid Checking", "USD"));

        send(post("/api/v1/connections/" + id + "/reconnected"), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("active"))
                .andExpect(jsonPath("$.newAccountsAvailable").value(false));

        assertThat(fake.secretsSeen).containsOnly(SECRET);
        assertThat(accounts.findByConnection(household, ownerId, id)).hasSize(1);
    }

    @Test
    void reconnectClearsTheDisconnectDate() throws Exception {
        UUID id = connection("active");
        connections.setDisconnectAt(household, id, Instant.parse("2026-12-20T00:00:00Z"));

        send(post("/api/v1/connections/" + id + "/reconnected"), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disconnectAt").doesNotExist());

        assertThat(reload(id).disconnectAt()).isNull();
    }

    @Test
    void failedReconnectKeepsTheDisconnectDate() throws Exception {
        UUID id = connection("active");
        Instant cutoff = Instant.parse("2026-12-20T00:00:00Z");
        connections.setDisconnectAt(household, id, cutoff);
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);

        send(post("/api/v1/connections/" + id + "/reconnected"), "").andExpect(status().isOk());

        assertThat(reload(id).disconnectAt()).isEqualTo(cutoff);
    }

    @Test
    void reconnectLeavesTheStatusWhenPlaidIsDown() throws Exception {
        UUID id = connection("needs_reconnect");
        connections.setNewAccountsAvailable(household, id, true);
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);

        send(post("/api/v1/connections/" + id + "/reconnected"), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("needs_reconnect"))
                .andExpect(jsonPath("$.newAccountsAvailable").value(true));
    }

    @Test
    void logoIsServedAsAPng() throws Exception {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2};
        UUID id =
                connections.insert(
                        household,
                        ownerId,
                        "plaid",
                        "item-logo",
                        "ins_1",
                        "Test Bank",
                        png,
                        cipher.encrypt(SECRET),
                        "shared");

        mvc.perform(get("/api/v1/connections/" + id + "/logo").with(owner))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Cache-Control", "max-age=86400, private"))
                .andExpect(content().bytes(png));
    }

    @Test
    void aConnectionWithNoLogoIsNotFound() throws Exception {
        UUID id = connection("active");

        mvc.perform(get("/api/v1/connections/" + id + "/logo").with(owner))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/connections/" + UUID.randomUUID() + "/logo").with(owner))
                .andExpect(status().isNotFound());
    }

    @Test
    void logoNeedsASession() throws Exception {
        mvc.perform(get("/api/v1/connections/" + UUID.randomUUID() + "/logo"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listShowsTheLimitAndLeavesRemovedConnectionsOut() throws Exception {
        UUID active = connection("active");
        connection("removed");

        mvc.perform(get("/api/v1/connections").with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plaidConfigured").value(true))
                .andExpect(jsonPath("$.itemLimit").value(2))
                .andExpect(jsonPath("$.itemsUsed").value(2))
                .andExpect(jsonPath("$.connections.length()").value(1))
                .andExpect(jsonPath("$.connections[0].id").value(active.toString()))
                .andExpect(jsonPath("$.connections[0].provider").value("plaid"))
                .andExpect(jsonPath("$.connections[0].institutionName").value("Test Bank"))
                .andExpect(jsonPath("$.connections[0].encryptedCredential").doesNotExist());
    }

    @Test
    void linkTokenIsCreatedUnderTheLimit() throws Exception {
        connection("active");

        send(post("/api/v1/connections/link-token"), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linkToken").value("link-sandbox-token"));

        assertThat(fake.modesSeen).containsExactly(new ConnectMode.New());
    }

    @Test
    void linkTokenIsRefusedAtTheItemLimit() throws Exception {
        connection("active");
        connection("removed");

        send(post("/api/v1/connections/link-token"), "")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("connection_limit_reached"));

        assertThat(fake.modesSeen).isEmpty();
    }

    @Test
    void linkTokenForAnExistingConnectionUsesItsCredential() throws Exception {
        UUID id = connection("needs_reconnect");

        send(post("/api/v1/connections/" + id + "/link-token"), "{\"mode\":\"reconnect\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linkToken").value("link-sandbox-token"));
        send(post("/api/v1/connections/" + id + "/link-token"), "{\"mode\":\"add_accounts\"}")
                .andExpect(status().isOk());
        send(post("/api/v1/connections/" + id + "/link-token"), "{\"mode\":\"other\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
        send(
                        post("/api/v1/connections/" + UUID.randomUUID() + "/link-token"),
                        "{\"mode\":\"reconnect\"}")
                .andExpect(status().isNotFound());

        assertThat(fake.modesSeen)
                .containsExactly(
                        new ConnectMode.Reconnect(new ProviderCredential(SECRET)),
                        new ConnectMode.AddAccounts(new ProviderCredential(SECRET)));
    }

    @Test
    void plaidDownWhileCreatingALinkTokenIs503() throws Exception {
        fake.connectFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);

        send(post("/api/v1/connections/link-token"), "")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("provider_unavailable"));
    }

    @Test
    void duplicateItemIsNotExchanged() throws Exception {
        linkedAccount(connection("active"), "Plaid Checking", "0000");

        send(post("/api/v1/connections"), EXCHANGE)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("duplicate_connection"));

        assertThat(fake.completeConnectCalls).hasValue(0);
    }

    @Test
    void anAccountOnARemovedConnectionIsNotADuplicate() throws Exception {
        linkedAccount(connection("removed"), "Plaid Checking", "0000");
        fake.newConnection =
                new NewConnection("item-new", "ins_1", "Test Bank", new ProviderCredential("x"));

        send(post("/api/v1/connections"), EXCHANGE).andExpect(status().isCreated());
    }

    @Test
    void exchangeStoresOnlyTheEncryptedToken() throws Exception {
        String token = "access-sandbox-brand-new-token";
        fake.newConnection =
                new NewConnection("item-new", "ins_1", "Test Bank", new ProviderCredential(token));
        fake.accounts =
                List.of(
                        providerAccount("acc-1", "Plaid Checking", "USD"),
                        providerAccount("acc-2", "Loonie", "CAD"));

        String body =
                send(post("/api/v1/connections"), EXCHANGE)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.connection.institutionName").value("Test Bank"))
                        .andExpect(jsonPath("$.connection.status").value("active"))
                        .andExpect(jsonPath("$.accounts.length()").value(1))
                        .andExpect(jsonPath("$.accounts[0].name").value("Plaid Checking"))
                        .andExpect(jsonPath("$.accounts[0].balance").value("110.00"))
                        .andExpect(jsonPath("$.skipped[0].name").value("Loonie"))
                        .andExpect(jsonPath("$.skipped[0].currency").value("CAD"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(body).doesNotContain(token);
        byte[] stored =
                jdbc.sql(
                                "select encrypted_credential from connections where external_id = 'item-new'")
                        .query(byte[].class)
                        .single();
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(token);
        assertThat(cipher.decrypt(stored)).isEqualTo(token);
        assertThat(
                        jdbc.sql("select count(*) from sync_jobs where state = 'queued'")
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void failedExchangeIsLinkFailedAndStoresNothing() throws Exception {
        fake.connectFailure = new ProviderException(ProviderException.Kind.FAILED);
        send(post("/api/v1/connections"), EXCHANGE)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error").value("link_failed"));

        fake.connectFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);
        send(post("/api/v1/connections"), EXCHANGE)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("provider_unavailable"));

        assertThat(connections.findAll(household)).isEmpty();
    }

    @Test
    void exchangeNeedsAPublicToken() throws Exception {
        send(post("/api/v1/connections"), "{\"publicToken\":\"\",\"institutionId\":\"ins_1\"}")
                .andExpect(status().isBadRequest());

        assertThat(fake.completeConnectCalls).hasValue(0);
    }

    @Test
    void disconnectKeepsAccountsAsManualByDefault() throws Exception {
        UUID id = connection("active");
        UUID account = linkedAccount(id, "Plaid Checking", "0000");

        send(delete("/api/v1/connections/" + id), "").andExpect(status().isNoContent());

        assertThat(fake.disconnected).containsExactly(SECRET);
        assertThat(reload(id).status()).isEqualTo("removed");
        Account kept = accounts.findById(household, ownerId, account).orElseThrow();
        assertThat(kept.source()).isEqualTo(AccountSource.MANUAL);
        assertThat(kept.closedOn()).isNull();
        assertThat(kept.balance()).isEqualByComparingTo("110.00");
        mvc.perform(get("/api/v1/connections").with(owner))
                .andExpect(jsonPath("$.connections.length()").value(0))
                .andExpect(jsonPath("$.itemsUsed").value(1));
    }

    @Test
    void disconnectWithCloseClosesThemToday() throws Exception {
        UUID id = connection("active");
        UUID account = linkedAccount(id, "Plaid Checking", "0000");

        send(delete("/api/v1/connections/" + id + "?accounts=close"), "")
                .andExpect(status().isNoContent());

        Account closed = accounts.findById(household, ownerId, account).orElseThrow();
        assertThat(closed.closedOn()).isEqualTo(LocalDate.of(2026, 11, 27));
        assertThat(closed.source()).isEqualTo(AccountSource.MANUAL);
        assertThat(closed.balance()).isEqualByComparingTo("110.00");
    }

    @Test
    void disconnectChangesNothingWhenPlaidIsDown() throws Exception {
        UUID id = connection("active");
        UUID account = linkedAccount(id, "Plaid Checking", "0000");
        fake.disconnectFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);

        send(delete("/api/v1/connections/" + id), "")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("provider_unavailable"));

        assertThat(reload(id).status()).isEqualTo("active");
        assertThat(accounts.findById(household, ownerId, account).orElseThrow().source())
                .isEqualTo(AccountSource.PROVIDER);
    }

    @Test
    void rateLimitedDisconnectChangesNothing() throws Exception {
        UUID id = connection("active");
        UUID account = linkedAccount(id, "Plaid Checking", "0000");
        // What the real Plaid provider throws when /item/remove is rate limited.
        fake.disconnectFailure =
                PlaidErrorResponses.fromDisconnect(
                        HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED", "RATE_LIMIT");

        send(delete("/api/v1/connections/" + id), "")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("provider_unavailable"));

        assertThat(reload(id).status()).isEqualTo("active");
        assertThat(accounts.findById(household, ownerId, account).orElseThrow().source())
                .isEqualTo(AccountSource.PROVIDER);
    }

    @Test
    void disconnectStillRemovesARevokedConnection() throws Exception {
        UUID id = connection("revoked");
        UUID account = linkedAccount(id, "Plaid Checking", "0000");
        fake.disconnectFailure = new ProviderException(ProviderException.Kind.REVOKED);

        send(delete("/api/v1/connections/" + id), "").andExpect(status().isNoContent());

        assertThat(reload(id).status()).isEqualTo("removed");
        assertThat(accounts.findById(household, ownerId, account).orElseThrow().source())
                .isEqualTo(AccountSource.MANUAL);
    }

    @Test
    void disconnectStillRemovesWhenPlaidRefuses() throws Exception {
        UUID id = connection("active");
        UUID account = linkedAccount(id, "Plaid Checking", "0000");
        fake.disconnectFailure = new ProviderException(ProviderException.Kind.FAILED);

        send(delete("/api/v1/connections/" + id + "?accounts=close"), "")
                .andExpect(status().isNoContent());

        assertThat(reload(id).status()).isEqualTo("removed");
        assertThat(accounts.findById(household, ownerId, account).orElseThrow().closedOn())
                .isEqualTo(LocalDate.of(2026, 11, 27));
    }

    @Test
    void disconnectWithDeleteRemovesEveryAccount() throws Exception {
        UUID id = connection("active");
        fake.accounts =
                List.of(
                        providerAccount("acc-1", "Plaid Checking", "USD"),
                        providerAccount("acc-2", "Plaid Saving", "USD"));
        fake.batch =
                new TransactionBatch(
                        List.of(transaction("t-1", "acc-1"), transaction("t-2", "acc-2")),
                        List.of(),
                        List.of(),
                        "c1");
        assertThat(syncer.sync(household, id)).isEqualTo(SyncOutcome.SYNCED);
        assertThat(rows("transactions")).isEqualTo(2);
        assertThat(rows("balance_snapshots")).isPositive();
        assertThat(rows("monthly_totals")).isPositive();

        send(delete("/api/v1/connections/" + id + "?accounts=delete"), "")
                .andExpect(status().isNoContent());

        assertThat(fake.disconnected).containsExactly(SECRET);
        assertThat(reload(id).status()).isEqualTo("removed");
        assertThat(accounts.findByConnection(household, ownerId, id)).isEmpty();
        assertThat(rows("accounts")).isZero();
        assertThat(rows("transactions")).isZero();
        assertThat(rows("balance_snapshots")).isZero();
        // Recomputed in the same transaction: the months that held only these rows are empty.
        assertThat(rows("monthly_totals")).isZero();
        assertThat(accounts.isTombstoned(household, id, "acc-1")).isTrue();
        assertThat(accounts.isTombstoned(household, id, "acc-2")).isTrue();
        mvc.perform(get("/api/v1/connections").with(owner))
                .andExpect(jsonPath("$.connections.length()").value(0))
                .andExpect(jsonPath("$.itemsUsed").value(1));
    }

    // An account moved to another household keeps syncing through this connection (AccountMove).
    // Removing the connection, even with "delete", leaves it there as a hand-entered account with
    // its history: deleting it is that household's call.
    @Test
    void disconnectKeepsAccountsMovedToAnotherHouseholdAsManual() throws Exception {
        UUID id = connection("active");
        UUID stays = linkedAccount(id, "Plaid Checking", "0000");
        UUID moved = linkedAccount(id, "Plaid Saving", "1111");
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id,
                          provider_transaction_id, date, amount, currency, pending, description)
                        values (gen_random_uuid(), :h, :a, 't-moved', :date, -5.00, 'USD', false,
                          'x')
                        """)
                .param("h", household)
                .param("a", moved)
                .param("date", LocalDate.of(2026, 11, 20))
                .update();
        UUID bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        UUID other = TestOwner.householdOf(jdbc, bob);
        new com.rankedfinance.user.MembershipRepository(jdbc)
                .add(other, ownerId, com.rankedfinance.user.Role.MEMBER);
        send(post("/api/v1/accounts/" + moved + "/move"), "{\"householdId\":\"" + other + "\"}")
                .andExpect(status().isOk());

        send(delete("/api/v1/connections/" + id + "?accounts=delete"), "")
                .andExpect(status().isNoContent());

        assertThat(fake.disconnected).containsExactly(SECRET);
        assertThat(accounts.findForJob(household, stays)).isEmpty();
        Account kept =
                TestHousehold.call(other, () -> accounts.findForJob(other, moved)).orElseThrow();
        assertThat(kept.source()).isEqualTo(AccountSource.MANUAL);
        assertThat(kept.connectionId()).isNull();
        assertThat(
                        TestHousehold.call(
                                other,
                                () ->
                                        jdbc.sql(
                                                        "select count(*) from transactions"
                                                                + " where account_id = :a")
                                                .param("a", moved)
                                                .query(Integer.class)
                                                .single()))
                .isEqualTo(1);
        assertThat(
                        TestHousehold.call(
                                other,
                                () ->
                                        jdbc.sql(
                                                        "select count(*) from balance_snapshots"
                                                                + " where account_id = :a")
                                                .param("a", moved)
                                                .query(Integer.class)
                                                .single()))
                .isEqualTo(1);
    }

    @Test
    void disconnectWithDeleteChangesNothingWhenPlaidIsDown() throws Exception {
        UUID id = connection("active");
        UUID account = linkedAccount(id, "Plaid Checking", "0000");
        fake.disconnectFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);

        send(delete("/api/v1/connections/" + id + "?accounts=delete"), "")
                .andExpect(status().isServiceUnavailable());

        assertThat(reload(id).status()).isEqualTo("active");
        assertThat(accounts.findById(household, ownerId, account)).isPresent();
    }

    @Test
    void unknownAccountsModeIsValidationFailed() throws Exception {
        UUID id = connection("active");
        UUID account = linkedAccount(id, "Plaid Checking", "0000");

        send(delete("/api/v1/connections/" + id + "?accounts=purge"), "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("accounts"))
                .andExpect(jsonPath("$.errors[0].message").value("Use keep, close, or delete."));

        assertThat(fake.disconnected).isEmpty();
        assertThat(reload(id).status()).isEqualTo("active");
        assertThat(accounts.findById(household, ownerId, account)).isPresent();
    }

    private static ProviderTransaction transaction(String id, String accountId) {
        return new ProviderTransaction(
                id,
                accountId,
                LocalDate.of(2026, 11, 20),
                null,
                new BigDecimal("-12.34"),
                "USD",
                false,
                null,
                "Coffee",
                "Cafe",
                "FOOD_AND_DRINK/COFFEE",
                null);
    }

    private int rows(String table) {
        // Every counted table is household data (V35); some rows no longer carry user_id.
        return jdbc.sql("select count(*) from " + table + " where household_id = :h")
                .param("h", household)
                .query(Integer.class)
                .single();
    }

    // --- Households (Task 7) ---

    private static final String PRIVATE_EXCHANGE =
            """
            {"publicToken":"public-sandbox-1","institutionId":"ins_1",
             "accounts":[{"name":"Plaid Checking","mask":"0000"}],"visibility":"private"}
            """;

    private String visibilityOf(UUID connectionId) {
        return jdbc.sql("select default_visibility from connections where id = :id")
                .param("id", connectionId)
                .query(String.class)
                .single();
    }

    /** A member of the owner's household who links a bank and keeps its accounts private. */
    private UUID membersPrivateBank(RequestPostProcessor member) throws Exception {
        fake.newConnection =
                new NewConnection("item-m", "ins_9", "Member Bank", new ProviderCredential("m"));
        fake.accounts = List.of(providerAccount("acc-m", "Secret Checking", "USD"));
        String body =
                sendAs(member, post("/api/v1/connections"), PRIVATE_EXCHANGE)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.accounts[0].visibility").value("private"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(body, "$.connection.id"));
    }

    @Test
    void exchangeKeepsTheAccountsPrivateWhenAsked() throws Exception {
        fake.newConnection =
                new NewConnection("item-new", "ins_1", "Test Bank", new ProviderCredential("x"));
        fake.accounts = List.of(providerAccount("acc-1", "Plaid Checking", "USD"));

        send(post("/api/v1/connections"), PRIVATE_EXCHANGE)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accounts[0].visibility").value("private"))
                .andExpect(jsonPath("$.accounts[0].ownedByYou").value(true));

        UUID id = connections.findAll(household).getFirst().id();
        assertThat(visibilityOf(id)).isEqualTo("private");
        assertThat(connections.findAll(household).getFirst().linkedByUserId()).isEqualTo(ownerId);
    }

    @Test
    void exchangeSharesByDefaultAndRefusesAnUnknownVisibility() throws Exception {
        send(post("/api/v1/connections"), EXCHANGE.replace("}\n", ",\"visibility\":\"secret\"}\n"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
        assertThat(fake.completeConnectCalls).hasValue(0);

        fake.newConnection =
                new NewConnection("item-new", "ins_1", "Test Bank", new ProviderCredential("x"));
        fake.accounts = List.of(providerAccount("acc-1", "Plaid Checking", "USD"));
        send(post("/api/v1/connections"), EXCHANGE)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accounts[0].visibility").value("shared"));
    }

    @Test
    void addingAccountsRecordsTheirVisibility() throws Exception {
        UUID id = connection("active");

        send(
                        post("/api/v1/connections/" + id + "/link-token"),
                        "{\"mode\":\"add_accounts\",\"visibility\":\"private\"}")
                .andExpect(status().isOk());
        assertThat(visibilityOf(id)).isEqualTo("private");

        // Leaving it out keeps the choice the linker made.
        send(post("/api/v1/connections/" + id + "/link-token"), "{\"mode\":\"add_accounts\"}")
                .andExpect(status().isOk());
        assertThat(visibilityOf(id)).isEqualTo("private");

        send(
                        post("/api/v1/connections/" + id + "/link-token"),
                        "{\"mode\":\"add_accounts\",\"visibility\":\"shared\"}")
                .andExpect(status().isOk());
        assertThat(visibilityOf(id)).isEqualTo("shared");

        // Reconnecting adds no accounts, so it leaves the choice alone.
        connections.setDefaultVisibility(household, id, "private");
        send(
                        post("/api/v1/connections/" + id + "/link-token"),
                        "{\"mode\":\"reconnect\",\"visibility\":\"shared\"}")
                .andExpect(status().isOk());
        assertThat(visibilityOf(id)).isEqualTo("private");
    }

    // The accounts added are the linker's, and so is the choice of who sees them.
    @Test
    void onlyTheLinkerMayAddAccountsFromABank() throws Exception {
        UUID id = connection("active");
        linkedAccount(id, "Plaid Checking", "0000");
        connections.setDefaultVisibility(household, id, "private");
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        RequestPostProcessor asMember = TestOwner.asMember(member, "m@example.com");

        for (String body :
                List.of(
                        "{\"mode\":\"add_accounts\",\"visibility\":\"shared\"}",
                        "{\"mode\":\"add_accounts\"}")) {
            sendAs(asMember, post("/api/v1/connections/" + id + "/link-token"), body)
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error").value("forbidden"));
        }
        assertThat(visibilityOf(id)).isEqualTo("private");
        assertThat(fake.modesSeen).isEmpty();
        // Repairing the login is anyone's to do.
        sendAs(
                        asMember,
                        post("/api/v1/connections/" + id + "/link-token"),
                        "{\"mode\":\"reconnect\"}")
                .andExpect(status().isOk());
    }

    // An abandoned Link changes nothing: the choice is stored only once the token is issued.
    @Test
    void aFailedAddAccountsTokenKeepsTheVisibility() throws Exception {
        UUID id = connection("active");
        fake.connectFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);

        send(
                        post("/api/v1/connections/" + id + "/link-token"),
                        "{\"mode\":\"add_accounts\",\"visibility\":\"private\"}")
                .andExpect(status().isServiceUnavailable());

        assertThat(visibilityOf(id)).isEqualTo("shared");
    }

    // Removing a bank ends the linker's connection: theirs to do, or an admin's.
    @Test
    void onlyTheLinkerOrAnAdminMayDisconnect() throws Exception {
        UUID id = connection("active");
        linkedAccount(id, "Plaid Checking", "0000");
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        RequestPostProcessor asMember = TestOwner.asMember(member, "m@example.com");

        sendAs(asMember, delete("/api/v1/connections/" + id), "")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("forbidden"));
        assertThat(reload(id).status()).isEqualTo("active");
        assertThat(fake.disconnected).isEmpty();

        // The member's own bank is theirs to remove.
        UUID membersBank =
                connections.insert(
                        household, member, "plaid", "item-m", "ins_1", "Bank", cipher.encrypt("m"));
        sendAs(asMember, delete("/api/v1/connections/" + membersBank), "")
                .andExpect(status().isNoContent());
        // And an admin may remove anyone's (the owner is the household's admin).
        UUID othersBank =
                connections.insert(
                        household, member, "plaid", "item-n", "ins_1", "Bank", cipher.encrypt("n"));
        linkedAccount(othersBank, "Joint", "1111");
        send(delete("/api/v1/connections/" + othersBank), "").andExpect(status().isNoContent());
        assertThat(reload(othersBank).status()).isEqualTo("removed");
    }

    @Test
    void aBankWithOnlySomeoneElsesPrivateAccountsIsNotFound() throws Exception {
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        RequestPostProcessor asMember = TestOwner.asMember(member, "m@example.com");
        UUID id = membersPrivateBank(asMember);

        mvc.perform(get("/api/v1/connections").with(owner))
                .andExpect(jsonPath("$.connections.length()").value(0))
                // Counting it would reveal it; the limit check still counts it.
                .andExpect(jsonPath("$.itemsUsed").value(0));
        send(post("/api/v1/connections/" + id + "/reconnected"), "")
                .andExpect(status().isNotFound());
        send(post("/api/v1/connections/" + id + "/link-token"), "{\"mode\":\"reconnect\"}")
                .andExpect(status().isNotFound());
        send(delete("/api/v1/connections/" + id), "").andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/connections").with(asMember))
                .andExpect(jsonPath("$.connections[0].id").value(id.toString()));
    }

    // Deleting a private account is its owner's call, so removing the bank keeps it, as manual.
    @Test
    void disconnectWithDeleteKeepsSomeoneElsesPrivateAccount() throws Exception {
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        RequestPostProcessor asMember = TestOwner.asMember(member, "m@example.com");
        UUID id = membersPrivateBank(asMember);
        UUID secret = accounts.findOnConnectionForJob(household, id).getFirst().id();
        // The owner's own shared account on the same bank makes it visible to the owner.
        UUID shared = linkedAccount(id, "Joint", "1111");

        send(delete("/api/v1/connections/" + id + "?accounts=delete"), "")
                .andExpect(status().isNoContent());

        assertThat(accounts.findById(household, ownerId, shared)).isEmpty();
        Account kept = accounts.findById(household, member, secret).orElseThrow();
        assertThat(kept.source()).isEqualTo(AccountSource.MANUAL);
        assertThat(kept.isPrivate()).isTrue();
        assertThat(kept.closedOn()).isNull();
    }

    @Test
    void theLimitCountsBanksTheViewerCannotSee() throws Exception {
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        membersPrivateBank(TestOwner.asMember(member, "m@example.com"));
        connection("active");

        // The limit is 2: the member's hidden bank and the owner's use it up.
        send(post("/api/v1/connections/link-token"), "")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("connection_limit_reached"));
    }
}
