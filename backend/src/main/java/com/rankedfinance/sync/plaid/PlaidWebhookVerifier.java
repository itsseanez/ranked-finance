package com.rankedfinance.sync.plaid;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Checks the {@code Plaid-Verification} header: a compact JWS (signed token) whose claims pin the
 * request body by SHA-256. Steps follow the Milestone 2b spike: ES256 only, key by {@code kid} and
 * not expired, signature, {@code iat} at most five minutes old, body hash in constant time. Any
 * failure, including a malformed header, is just {@code false}; nothing is logged because the
 * header and body are sensitive.
 */
class PlaidWebhookVerifier {

    static final Duration MAX_AGE = Duration.ofMinutes(5);

    private final VerificationKeys keys;
    private final Clock clock;

    PlaidWebhookVerifier(VerificationKeys keys, Clock clock) {
        this.keys = keys;
        this.clock = clock;
    }

    boolean verify(byte[] rawBody, String plaidVerificationHeader) {
        if (rawBody == null
                || plaidVerificationHeader == null
                || plaidVerificationHeader.isBlank()) {
            return false;
        }
        try {
            SignedJWT jwt = SignedJWT.parse(plaidVerificationHeader);
            if (!JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm())) {
                return false;
            }
            Optional<VerificationKeys.VerificationKey> found =
                    keys.byKid(jwt.getHeader().getKeyID());
            if (found.isEmpty()) {
                return false;
            }
            Instant now = clock.instant();
            Instant expiredAt = found.get().expiredAt();
            if (expiredAt != null && !expiredAt.isAfter(now)) {
                return false;
            }
            if (!jwt.verify(new ECDSAVerifier(found.get().key()))) {
                return false;
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date iat = claims.getIssueTime();
            if (iat == null || iat.toInstant().isBefore(now.minus(MAX_AGE))) {
                return false;
            }
            String expected = claims.getStringClaim("request_body_sha256");
            if (expected == null) {
                return false;
            }
            byte[] actual = sha256Hex(rawBody).getBytes(StandardCharsets.UTF_8);
            return MessageDigest.isEqual(actual, expected.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    private static String sha256Hex(byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
