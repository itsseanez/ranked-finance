package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;

/** No session and no CSRF token anywhere: the signature is the only credential. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, WebhookControllerTest.Config.class})
@ExtendWith(OutputCaptureExtension.class)
class WebhookControllerTest {

    static final String URL = "/api/v1/webhooks/plaid";

    @org.springframework.boot.test.context.TestConfiguration
    static class Config {
        @org.springframework.context.annotation.Bean
        FakeDataProvider fakeDataProvider() {
            return new FakeDataProvider();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired FakeDataProvider fake;
    @Autowired ConnectionRepository connections;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID connection;

    @BeforeEach
    void setUp() {
        fake.reset();
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        connection =
                connections.insert(
                        household,
                        owner,
                        "plaid",
                        "item-secret-1",
                        "ins_1",
                        "Bank",
                        new byte[] {1});
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    long queuedJobs() {
        return jdbc.sql("select count(*) from sync_jobs where state = 'queued'")
                .query(Long.class)
                .single();
    }

    /**
     * Sends a webhook as Plaid does: with no household on the thread, so the handler must find the
     * connection's household itself (WebhookEvents), not borrow the test's.
     */
    private ResultActions webhook(RequestBuilder request) throws Exception {
        return TestHousehold.callWithNone(() -> mvc.perform(request));
    }

    @Test
    void unsignedWebhookIs401() throws Exception {
        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.error").value("unauthenticated"))
                .andExpect(jsonPath("$.detail").value("Webhook signature is not valid."));
        assertThat(queuedJobs()).isZero();
    }

    @Test
    void webhookNeedsNoSessionOrCsrf() throws Exception {
        fake.webhookResult = Optional.of(new ProviderEvent.Ignored("test"));

        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
    }

    @Test
    void webhookForAnUnknownItemIsOkAndIgnored(CapturedOutput output) throws Exception {
        fake.webhookResult = Optional.of(new ProviderEvent.SyncAvailable("item-never-seen-xyz"));

        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        assertThat(queuedJobs()).isZero();
        assertThat(output.getAll())
                .contains("Webhook for an unknown connection ignored")
                .doesNotContain("item-never-seen-xyz");
    }

    @Test
    void aMissingItemIdIsTreatedAsUnknown() throws Exception {
        fake.webhookResult = Optional.of(new ProviderEvent.SyncAvailable(null));

        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        assertThat(queuedJobs()).isZero();
    }

    @Test
    void syncWebhookQueuesOneJob() throws Exception {
        fake.webhookResult = Optional.of(new ProviderEvent.SyncAvailable("item-secret-1"));

        for (int i = 0; i < 3; i++) {
            webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk());
        }

        assertThat(queuedJobs()).isEqualTo(1);
    }

    @Test
    void loginRequiredWebhookFlagsTheConnection() throws Exception {
        fake.webhookResult = Optional.of(new ProviderEvent.LoginRequired("item-secret-1"));

        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        assertThat(connections.findById(household, connection).orElseThrow().status())
                .isEqualTo("needs_reconnect");
    }

    @Test
    void revokedAndNewAccountsWebhooksUpdateTheConnection() throws Exception {
        fake.webhookResult = Optional.of(new ProviderEvent.NewAccountsAvailable("item-secret-1"));
        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
        assertThat(connections.findById(household, connection).orElseThrow().newAccountsAvailable())
                .isTrue();

        fake.webhookResult = Optional.of(new ProviderEvent.Revoked("item-secret-1"));
        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
        assertThat(connections.findById(household, connection).orElseThrow().status())
                .isEqualTo("revoked");
    }

    @Test
    void disconnectSoonStoresTheDate() throws Exception {
        Instant at = Instant.parse("2027-01-15T00:00:00Z");
        fake.webhookResult = Optional.of(new ProviderEvent.DisconnectSoon("item-secret-1", at));

        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        assertThat(connections.findById(household, connection).orElseThrow().disconnectAt())
                .isEqualTo(at);
    }

    @Test
    void aVerifiedBodyThatIsNotJsonIs400() throws Exception {
        fake.webhookFailure = new IllegalArgumentException("not json");

        webhook(post(URL).content("nope").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }

    @Test
    void oversizedBodyIs400() throws Exception {
        fake.webhookResult = Optional.of(new ProviderEvent.Ignored("test"));
        byte[] big = new byte[65_537];
        java.util.Arrays.fill(big, (byte) 'a');

        webhook(post(URL).content(big).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }

    // The webhook arrives with no session, so no household: it finds the connection's own through
    // the narrow lookup, even when the person who linked it now works in another household.
    @Test
    void webhookFindsItsHouseholdWithNoContext() throws Exception {
        UUID other = new com.rankedfinance.user.HouseholdRepository(jdbc).create("Other", "USD");
        new com.rankedfinance.user.MembershipRepository(jdbc)
                .add(other, owner, com.rankedfinance.user.Role.ADMIN);
        new com.rankedfinance.user.UserRepository(jdbc).setCurrentHousehold(owner, other);
        fake.webhookResult = Optional.of(new ProviderEvent.SyncAvailable("item-secret-1"));

        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        assertThat(jdbc.sql("select household_id from sync_jobs").query(UUID.class).list())
                .containsExactly(household);

        fake.webhookResult = Optional.of(new ProviderEvent.LoginRequired("item-secret-1"));
        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
        assertThat(connections.findById(household, connection).orElseThrow().status())
                .isEqualTo("needs_reconnect");
    }

    @Test
    void aRemovedConnectionIgnoresItsWebhooks() throws Exception {
        connections.setStatus(household, connection, "removed");
        fake.webhookResult = Optional.of(new ProviderEvent.SyncAvailable("item-secret-1"));

        webhook(post(URL).content("{}").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        assertThat(queuedJobs()).isZero();
    }
}
