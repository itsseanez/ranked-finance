package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class PlaidVerificationKeysTest {

    @Test
    void unknownKidIsFetchedOnceThenCached() throws Exception {
        ECKey ec = new ECKeyGenerator(Curve.P_256).keyID("kid-9").generate().toPublicJWK();
        String body =
                "{\"key\":{\"alg\":\"ES256\",\"crv\":\"P-256\",\"kty\":\"EC\",\"use\":\"sig\","
                        + "\"x\":\""
                        + ec.getX()
                        + "\",\"y\":\""
                        + ec.getY()
                        + "\",\"kid\":\"kid-9\",\"created_at\":1560000000,\"expired_at\":null},"
                        + "\"request_id\":\"r\"}";
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://sandbox.plaid.com/webhook_verification_key/get"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        var props = new PlaidProperties("id", "secret", "sandbox", false, null, null, null);
        var keys = new PlaidVerificationKeys(new PlaidClient(builder, props));

        Optional<VerificationKeys.VerificationKey> first = keys.byKid("kid-9");
        Optional<VerificationKeys.VerificationKey> second = keys.byKid("kid-9");

        assertThat(first).isPresent();
        assertThat(first.get().expiredAt()).isNull();
        assertThat(first.get().key().getX()).isEqualTo(ec.getX());
        assertThat(second).isPresent();
        server.verify(); // exactly one request was expected; a second would have failed
    }

    @Test
    void expiredAtIsConvertedToInstant() throws Exception {
        ECKey ec = new ECKeyGenerator(Curve.P_256).keyID("k").generate().toPublicJWK();
        String body =
                "{\"key\":{\"alg\":\"ES256\",\"crv\":\"P-256\",\"kty\":\"EC\",\"use\":\"sig\","
                        + "\"x\":\""
                        + ec.getX()
                        + "\",\"y\":\""
                        + ec.getY()
                        + "\",\"kid\":\"k\",\"created_at\":1,\"expired_at\":1560000000}}";
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://sandbox.plaid.com/webhook_verification_key/get"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        var props = new PlaidProperties("id", "secret", "sandbox", false, null, null, null);
        var keys = new PlaidVerificationKeys(new PlaidClient(builder, props));

        assertThat(keys.byKid("k").orElseThrow().expiredAt())
                .isEqualTo(Instant.ofEpochSecond(1560000000L));
    }
}
