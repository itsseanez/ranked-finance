package com.rankedfinance.sync.plaid;

import com.nimbusds.jose.jwk.ECKey;
import java.time.Instant;
import java.util.Optional;

/** Looks up the public key that signed a webhook, by the JWS header's {@code kid}. */
interface VerificationKeys {

    Optional<VerificationKey> byKid(String kid);

    /** {@code expiredAt} is null while the key is active. */
    record VerificationKey(ECKey key, Instant expiredAt) {}
}
