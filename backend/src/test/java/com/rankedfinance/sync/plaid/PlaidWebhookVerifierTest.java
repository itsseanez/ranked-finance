package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HexFormat;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PlaidWebhookVerifierTest {

    private static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");
    private static final byte[] BODY =
            "{\"webhook_type\":\"TRANSACTIONS\",\"webhook_code\":\"SYNC_UPDATES_AVAILABLE\"}"
                    .getBytes(StandardCharsets.UTF_8);

    private ECKey key;
    private Instant keyExpiry;
    private PlaidWebhookVerifier verifier;

    @BeforeEach
    void setUp() throws Exception {
        key = new ECKeyGenerator(Curve.P_256).keyID("kid-1").generate();
        keyExpiry = null;
        VerificationKeys keys =
                kid ->
                        kid.equals("kid-1")
                                ? Optional.of(
                                        new VerificationKeys.VerificationKey(
                                                key.toPublicJWK(), keyExpiry))
                                : Optional.empty();
        verifier = new PlaidWebhookVerifier(keys, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private String sign(Instant iat, byte[] body) throws Exception {
        JWTClaimsSet claims =
                new JWTClaimsSet.Builder()
                        .issueTime(Date.from(iat))
                        .claim("request_body_sha256", sha256Hex(body))
                        .build();
        SignedJWT jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("kid-1").build(), claims);
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }

    @Test
    void validWebhookIsAccepted() throws Exception {
        assertThat(verifier.verify(BODY, sign(NOW, BODY))).isTrue();
    }

    @Test
    void algNoneIsRejected() throws Exception {
        String h = b64("{\"alg\":\"none\",\"kid\":\"kid-1\"}");
        String p =
                b64(
                        "{\"iat\":"
                                + NOW.getEpochSecond()
                                + ",\"request_body_sha256\":\""
                                + sha256Hex(BODY)
                                + "\"}");
        assertThat(verifier.verify(BODY, h + "." + p + ".")).isFalse();
    }

    @Test
    void hs256IsRejected() throws Exception {
        byte[] secret = new byte[32];
        JWTClaimsSet claims =
                new JWTClaimsSet.Builder()
                        .issueTime(Date.from(NOW))
                        .claim("request_body_sha256", sha256Hex(BODY))
                        .build();
        SignedJWT jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("kid-1").build(), claims);
        JWSSigner signer = new MACSigner(secret);
        jwt.sign(signer);
        assertThat(verifier.verify(BODY, jwt.serialize())).isFalse();
    }

    @Test
    void unknownKidIsRejected() throws Exception {
        SignedJWT jwt =
                new SignedJWT(
                        new JWSHeader.Builder(JWSAlgorithm.ES256).keyID("other").build(),
                        new JWTClaimsSet.Builder()
                                .issueTime(Date.from(NOW))
                                .claim("request_body_sha256", sha256Hex(BODY))
                                .build());
        jwt.sign(new ECDSASigner(key));
        assertThat(verifier.verify(BODY, jwt.serialize())).isFalse();
    }

    @Test
    void expiredKeyIsRejected() throws Exception {
        keyExpiry = NOW.minusSeconds(1);
        assertThat(verifier.verify(BODY, sign(NOW, BODY))).isFalse();
    }

    @Test
    void signatureFromAnotherKeyIsRejected() throws Exception {
        String header = sign(NOW, BODY);
        key = new ECKeyGenerator(Curve.P_256).keyID("kid-1").generate();
        assertThat(verifier.verify(BODY, header)).isFalse();
    }

    @Test
    void iatOlderThanFiveMinutesIsRejected() throws Exception {
        Instant iat = NOW.minus(Duration.ofMinutes(5)).minusSeconds(1);
        assertThat(verifier.verify(BODY, sign(iat, BODY))).isFalse();
    }

    @Test
    void iatJustUnderFiveMinutesIsAccepted() throws Exception {
        Instant iat = NOW.minus(Duration.ofMinutes(5)).plusSeconds(1);
        assertThat(verifier.verify(BODY, sign(iat, BODY))).isTrue();
    }

    @Test
    void changedBodyIsRejected() throws Exception {
        String header = sign(NOW, BODY);
        byte[] changed =
                (new String(BODY, StandardCharsets.UTF_8) + " ").getBytes(StandardCharsets.UTF_8);
        assertThat(verifier.verify(changed, header)).isFalse();
    }

    @Test
    void missingHeaderIsRejected() {
        assertThat(verifier.verify(BODY, null)).isFalse();
        assertThat(verifier.verify(BODY, "")).isFalse();
    }

    @Test
    void garbageHeaderIsRejected() {
        assertThat(verifier.verify(BODY, "not-a-jwt")).isFalse();
        assertThat(verifier.verify(BODY, "a.b.c")).isFalse();
    }

    private static String b64(String s) {
        return java.util.Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }
}
