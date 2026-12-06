package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class PlaidVerificationKeysTest {

    private static final String URL = "https://sandbox.plaid.com/webhook_verification_key/get";

    /** A clock the test can move forward. */
    private static final class MovableClock extends Clock {
        Instant now = Instant.parse("2026-12-05T12:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private MockRestServiceServer server;
    private MovableClock clock;
    private PlaidVerificationKeys keys;
    private ECKey ec;

    @BeforeEach
    void setUp() throws Exception {
        ec = new ECKeyGenerator(Curve.P_256).keyID("kid-9").generate().toPublicJWK();
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        clock = new MovableClock();
        var props = new PlaidProperties("id", "secret", "sandbox", false, null, null, null);
        keys = new PlaidVerificationKeys(new PlaidClient(builder, props), clock);
    }

    private String keyBody(String kid, String expiredAt) {
        return "{\"key\":{\"alg\":\"ES256\",\"crv\":\"P-256\",\"kty\":\"EC\",\"use\":\"sig\","
                + "\"x\":\""
                + ec.getX()
                + "\",\"y\":\""
                + ec.getY()
                + "\",\"kid\":\""
                + kid
                + "\",\"created_at\":1560000000,\"expired_at\":"
                + expiredAt
                + "},\"request_id\":\"r\"}";
    }

    private void respondWith(String body) {
        server.expect(requestTo(URL)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    @Test
    void unknownKidIsFetchedOnceThenCached() {
        respondWith(keyBody("kid-9", "null"));

        Optional<VerificationKeys.VerificationKey> first = keys.byKid("kid-9");
        Optional<VerificationKeys.VerificationKey> second = keys.byKid("kid-9");

        assertThat(first).isPresent();
        assertThat(first.get().expiredAt()).isNull();
        assertThat(first.get().key().getX()).isEqualTo(ec.getX());
        assertThat(second).isPresent();
        server.verify(); // exactly one request was expected; a second would have failed
    }

    @Test
    void expiredAtIsConvertedToInstant() {
        respondWith(keyBody("k", "1560000000"));

        assertThat(keys.byKid("k").orElseThrow().expiredAt())
                .isEqualTo(Instant.ofEpochSecond(1560000000L));
    }

    @Test
    void cachedActiveKeyIsRefetchedAfterAnHour() {
        respondWith(keyBody("kid-9", "null"));
        respondWith(keyBody("kid-9", "1560000000"));
        assertThat(keys.byKid("kid-9").orElseThrow().expiredAt()).isNull();

        clock.now = clock.now.plus(PlaidVerificationKeys.ACTIVE_KEY_TTL).plusSeconds(1);

        assertThat(keys.byKid("kid-9").orElseThrow().expiredAt())
                .isEqualTo(Instant.ofEpochSecond(1560000000L));
        server.verify();
    }

    @Test
    void activeKeyIsNotRefetchedBeforeAnHour() {
        respondWith(keyBody("kid-9", "null"));
        keys.byKid("kid-9");

        clock.now = clock.now.plus(Duration.ofMinutes(59));

        assertThat(keys.byKid("kid-9")).isPresent();
        server.verify();
    }

    @Test
    void failedRefetchKeepsServingTheCachedKey() {
        respondWith(keyBody("kid-9", "null"));
        server.expect(requestTo(URL)).andRespond(withServerError());
        keys.byKid("kid-9");

        clock.now = clock.now.plus(PlaidVerificationKeys.ACTIVE_KEY_TTL).plusSeconds(1);

        assertThat(keys.byKid("kid-9")).isPresent();
        server.verify();
    }

    // Plaid often sends two webhooks at once (seen in Sandbox right after a restart). The second
    // must wait for the first one's key fetch, not be throttled into a 401.
    @Test
    void secondLookupOfANewKidWaitsForTheFetchInFlight() throws Exception {
        var fetching = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        server.expect(requestTo(URL))
                .andRespond(
                        request -> {
                            fetching.countDown();
                            try {
                                release.await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            return withSuccess(keyBody("kid-9", "null"), MediaType.APPLICATION_JSON)
                                    .createResponse(request);
                        });
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Optional<VerificationKeys.VerificationKey>> first =
                    pool.submit(() -> keys.byKid("kid-9"));
            assertThat(fetching.await(5, TimeUnit.SECONDS)).isTrue();
            Future<Optional<VerificationKeys.VerificationKey>> second =
                    pool.submit(() -> keys.byKid("kid-9"));
            // Give the second lookup time to reach the throttle while the fetch is in flight.
            Thread.sleep(300);
            release.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS)).isPresent();
            assertThat(second.get(5, TimeUnit.SECONDS)).isPresent();
        } finally {
            release.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        server.verify();
    }

    @Test
    void unknownKidFetchesAreThrottled() {
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThat(keys.byKid("random-1")).isEmpty();

        server.reset();
        server.expect(never(), requestTo(URL));
        clock.now = clock.now.plusSeconds(9);

        assertThat(keys.byKid("random-2")).isEmpty();
        server.verify();
    }

    @Test
    void throttleAllowsAFetchAfterTenSeconds() {
        server.expect(requestTo(URL)).andRespond(withServerError());
        assertThat(keys.byKid("random-1")).isEmpty();

        server.reset();
        clock.now = clock.now.plus(PlaidVerificationKeys.UNKNOWN_KID_FETCH_INTERVAL);
        respondWith(keyBody("kid-9", "null"));

        assertThat(keys.byKid("kid-9")).isPresent();
        server.verify();
    }
}
