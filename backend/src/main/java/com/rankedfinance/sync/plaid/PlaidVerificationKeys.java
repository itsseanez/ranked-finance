package com.rankedfinance.sync.plaid;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Caches Plaid's webhook verification keys by {@code kid}. An unknown {@code kid} is fetched once
 * and kept; a failed fetch is not cached, so Plaid being down only rejects that one webhook (Plaid
 * retries). Expiry is checked by the verifier on every use, not here.
 */
class PlaidVerificationKeys implements VerificationKeys {

    private final PlaidClient client;
    private final ConcurrentHashMap<String, VerificationKey> cache = new ConcurrentHashMap<>();

    PlaidVerificationKeys(PlaidClient client) {
        this.client = client;
    }

    @Override
    public Optional<VerificationKey> byKid(String kid) {
        if (kid == null || kid.isBlank()) {
            return Optional.empty();
        }
        VerificationKey cached = cache.get(kid);
        if (cached != null) {
            return Optional.of(cached);
        }
        PlaidJson.WebhookKey k;
        try {
            var response = client.webhookVerificationKeyGet(kid);
            k = response == null ? null : response.key();
        } catch (PlaidApiException | PlaidUnavailableException e) {
            return Optional.empty();
        }
        if (k == null || k.x() == null || k.y() == null || !"P-256".equals(k.crv())) {
            return Optional.empty();
        }
        ECKey ec =
                new ECKey.Builder(Curve.P_256, new Base64URL(k.x()), new Base64URL(k.y()))
                        .keyID(kid)
                        .build();
        Instant expiredAt = k.expiredAt() == null ? null : Instant.ofEpochSecond(k.expiredAt());
        VerificationKey key = new VerificationKey(ec, expiredAt);
        cache.put(kid, key);
        return Optional.of(key);
    }
}
