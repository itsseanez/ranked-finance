package com.rankedfinance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.rankedfinance.user.UserRepository;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.RestClient;

/**
 * Runs the whole Plaid flow against canned Plaid responses with debug logging on, then checks that
 * no token, secret, key, or item id reached the log output. The real {@code PlaidDataProvider},
 * webhook verifier, and encryption run; only Plaid's HTTP responses are canned.
 */
@SpringBootTest(
        properties = {
            "app.plaid.client-id=test-client-id",
            "app.plaid.secret=" + NoSecretsInLogsTest.PLAID_SECRET,
            "app.plaid.webhook-url=https://example.test/api/v1/webhooks/plaid",
            "app.encryption.key=" + NoSecretsInLogsTest.ENCRYPTION_KEY,
            "logging.level.com.rankedfinance=DEBUG",
            "logging.level.org.springframework.web.client=DEBUG"
        })
@AutoConfigureMockMvc
@Import({
    TestcontainersConfiguration.class,
    FixedClock.class,
    NoSecretsInLogsTest.PlaidServer.class
})
@ExtendWith(OutputCaptureExtension.class)
class NoSecretsInLogsTest {

    static final String PLAID_SECRET = "0123456789abcdef0123456789abcd";
    // 32 bytes of 0x01: a test-only value, never a real one.
    static final String ENCRYPTION_KEY = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=";

    private static final String BASE = "https://sandbox.plaid.com";
    private static final String ITEM_ID = "item-a1b2c3d4e5f60718293a4b5c6d7e8f90"; // 37 characters
    private static final String ACCESS_TOKEN = "access-sandbox-" + UUID.randomUUID();
    private static final String PUBLIC_TOKEN = "public-sandbox-" + UUID.randomUUID();
    private static final Pattern TOKEN =
            Pattern.compile(
                    "(access|public|link)-(sandbox|development|production)"
                            + "-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /**
     * Supplies the {@code RestClient.Builder} that {@code PlaidClient} builds from, already bound
     * to a mock server, so no request leaves the machine.
     */
    @TestConfiguration
    static class PlaidServer {
        MockRestServiceServer server;

        @Bean
        @Primary
        RestClient.Builder plaidRestClientBuilder() {
            RestClient.Builder builder = RestClient.builder();
            server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
            return builder;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired PlaidServer plaid;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void noTokenSecretOrKeyReachesTheLogs(CapturedOutput output) throws Exception {
        // For this test only: Spring MVC logs request and response bodies at DEBUG, such as the
        // link token the API returns.
        withDebug(List.of("org.springframework.web"), () -> sendPlaidFlow(output));
    }

    private void sendPlaidFlow(CapturedOutput output) throws Exception {
        ECKey webhookKey = new ECKeyGenerator(Curve.P_256).keyID("kid-1").generate();
        AtomicBoolean plaidFails = new AtomicBoolean(false);
        expectPlaid(webhookKey, plaidFails);

        UUID ownerId = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, ownerId));
        TestOwner.setTimeZone(jdbc, ownerId, "America/Los_Angeles");

        // link token
        send(post("/api/v1/connections/link-token"), ownerId, "").andExpectStatus(200);

        // exchange the public token
        String exchange =
                "{\"publicToken\":\""
                        + PUBLIC_TOKEN
                        + "\",\"institutionId\":\"ins_109508\",\"accounts\":[]}";
        send(post("/api/v1/connections"), ownerId, exchange).andExpectStatus(201);
        UUID connectionId = jdbc.sql("select id from connections").query(UUID.class).single();

        // update-mode link token: sends the decrypted access token to Plaid
        send(
                        post("/api/v1/connections/" + connectionId + "/link-token"),
                        ownerId,
                        "{\"mode\":\"reconnect\"}")
                .andExpectStatus(200);

        // a full sync, then a signed webhook through the real verifier
        send(post("/api/v1/connections/" + connectionId + "/reconnected"), ownerId, "")
                .andExpectStatus(200);
        byte[] webhook =
                ("{\"webhook_type\":\"TRANSACTIONS\",\"webhook_code\":\"SYNC_UPDATES_AVAILABLE\","
                                + "\"item_id\":\""
                                + ITEM_ID
                                + "\"}")
                        .getBytes(StandardCharsets.UTF_8);
        // As Plaid sends it: with no household, which the handler finds itself.
        TestHousehold.callWithNone(
                        () ->
                                mvc.perform(
                                        post("/api/v1/webhooks/plaid")
                                                .header(
                                                        "Plaid-Verification",
                                                        sign(webhookKey, webhook))
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content(webhook)))
                .andExpect(status().isOk());

        // a Plaid error response
        plaidFails.set(true);
        send(post("/api/v1/connections/" + connectionId + "/reconnected"), ownerId, "")
                .andExpectStatus(200);
        assertThat(
                        jdbc.sql("select status from connections where id = :id")
                                .param("id", connectionId)
                                .query(String.class)
                                .single())
                .isEqualTo("needs_reconnect");
        plaidFails.set(false);

        // disconnect, which sends the stored token back to Plaid
        send(delete("/api/v1/connections/" + connectionId), ownerId, "").andExpectStatus(204);

        String logs = output.getAll();
        assertThat(TOKEN.matcher(logs).find()).as("a Plaid token in the logs").isFalse();
        assertThat(logs).doesNotContain(PLAID_SECRET);
        assertThat(logs).doesNotContain(ENCRYPTION_KEY);
        assertThat(logs).doesNotContain(ITEM_ID);
    }

    // Invite tokens are shown once, stored only as a hash, and never logged (spec, Invites): not
    // when the link is created, accepted, or refused.
    @Test
    void tokenNeverLogged(CapturedOutput output) throws Exception {
        // For this test only: Spring MVC (request and response bodies) and Spring Security (each
        // request's path) log at DEBUG too.
        withDebug(
                List.of("org.springframework.web", "org.springframework.security"),
                () -> sendInvites(output));
    }

    private interface Steps {
        void run() throws Exception;
    }

    private void withDebug(List<String> loggers, Steps steps) throws Exception {
        LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
        loggers.forEach(logger -> logging.setLogLevel(logger, LogLevel.DEBUG));
        try {
            steps.run();
        } finally {
            loggers.forEach(logger -> logging.setLogLevel(logger, null));
        }
    }

    private void sendInvites(CapturedOutput output) throws Exception {
        UUID ownerId = TestOwner.create(jdbc);
        var created =
                mvc.perform(
                                post("/api/v1/household/invites")
                                        .with(TestOwner.asAdmin(ownerId, TestOwner.EMAIL))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"role\":\"member\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        String body = created.getResponse().getContentAsString();
        String token = body.substring(body.indexOf('#') + 1, body.indexOf('#') + 44);
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        String wrongToken = "w".repeat(43);

        // Preview the invite, with the real token and a wrong one.
        for (String sent : new String[] {wrongToken, token}) {
            mvc.perform(
                    post("/api/v1/invites/preview")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"" + sent + "\"}"));
        }
        // A fresh link for the same invite: a new token, which mustn't be logged either.
        String inviteId = jdbcIdOfOnlyInvite(ownerId);
        String freshBody =
                mvc.perform(
                                post("/api/v1/household/invites/" + inviteId + "/link")
                                        .with(TestOwner.asAdmin(ownerId, TestOwner.EMAIL))
                                        .with(csrf()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String freshToken =
                freshBody.substring(freshBody.indexOf('#') + 1, freshBody.indexOf('#') + 44);
        assertThat(freshToken).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(token);

        for (String sent : new String[] {wrongToken, freshToken}) {
            mvc.perform(
                    post("/api/v1/invites/accept")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(
                                    "{\"token\":\""
                                            + sent
                                            + "\",\"displayName\":\"Sam\","
                                            + "\"email\":\"sam@example.com\"}"));
        }

        String logs = output.getAll();
        assertThat(logs).contains("/api/v1/invites/accept");
        assertThat(logs).contains("/api/v1/invites/preview");
        assertThat(logs).contains("/link");
        assertThat(logs).doesNotContain(token);
        assertThat(logs).doesNotContain(freshToken);
        assertThat(logs).doesNotContain(wrongToken);
    }

    private String jdbcIdOfOnlyInvite(UUID ownerId) {
        return TestHousehold.call(
                TestOwner.householdOf(jdbc, ownerId),
                () -> jdbc.sql("select id from invitations").query(UUID.class).single().toString());
    }

    private void expectPlaid(ECKey webhookKey, AtomicBoolean plaidFails) {
        var server = plaid.server;
        ok(server, "/link/token/create", fixture("link-token-create"));
        ok(
                server,
                "/item/public_token/exchange",
                "{\"access_token\":\""
                        + ACCESS_TOKEN
                        + "\",\"item_id\":\""
                        + ITEM_ID
                        + "\",\"request_id\":\"req-exchange-1\"}");
        ok(server, "/item/get", fixture("item-get"));
        ok(server, "/institutions/get_by_id", fixture("institutions-get-by-id"));
        ok(server, "/liabilities/get", fixture("liabilities-get"));
        ok(server, "/transactions/sync", fixture("transactions-sync-page-2"));
        ok(server, "/item/remove", fixture("item-remove"));
        ECKey pub = webhookKey.toPublicJWK();
        ok(
                server,
                "/webhook_verification_key/get",
                "{\"key\":{\"alg\":\"ES256\",\"crv\":\"P-256\",\"kty\":\"EC\",\"use\":\"sig\","
                        + "\"x\":\""
                        + pub.getX()
                        + "\",\"y\":\""
                        + pub.getY()
                        + "\",\"kid\":\"kid-1\",\"created_at\":1560000000,\"expired_at\":null},"
                        + "\"request_id\":\"r\"}");
        server.expect(manyTimes(), requestTo(BASE + "/accounts/get"))
                .andRespond(
                        request ->
                                plaidFails.get()
                                        ? withStatus(HttpStatus.BAD_REQUEST)
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .body(fixture("error-item-login-required"))
                                                .createResponse(request)
                                        : withSuccess(
                                                        fixture("accounts-get"),
                                                        MediaType.APPLICATION_JSON)
                                                .createResponse(request));
    }

    private static void ok(MockRestServiceServer server, String path, String body) {
        server.expect(manyTimes(), requestTo(BASE + path))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private Sent send(MockHttpServletRequestBuilder request, UUID ownerId, String json)
            throws Exception {
        var result =
                mvc.perform(
                        request.with(TestOwner.asAdmin(ownerId, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json));
        return new Sent(result.andReturn().getResponse().getStatus());
    }

    /** The response status, checked so a failing step can't make the log check pass for free. */
    private record Sent(int status) {
        void andExpectStatus(int expected) {
            assertThat(status).isEqualTo(expected);
        }
    }

    private static String sign(ECKey key, byte[] body) throws Exception {
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        JWTClaimsSet claims =
                new JWTClaimsSet.Builder()
                        .issueTime(Date.from(FixedClock.NOW))
                        .claim("request_body_sha256", sha)
                        .build();
        SignedJWT jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("kid-1").build(), claims);
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    private static String fixture(String name) {
        try (InputStream in =
                NoSecretsInLogsTest.class.getResourceAsStream("/plaid/" + name + ".json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
