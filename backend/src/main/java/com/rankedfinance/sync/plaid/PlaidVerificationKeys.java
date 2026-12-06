package com.rankedfinance.sync.plaid;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Caches Plaid's webhook verification keys by {@code kid}. An unknown {@code kid} is fetched and
 * kept; a failed fetch is not cached. Two limits protect us and Plaid: an active key is re-fetched
 * after an hour so a later expiry is noticed, and unknown-{@code kid} fetches (which any
 * unauthenticated caller can trigger) are throttled globally. Expiry itself is checked by the
 * verifier on every use.
 */
class PlaidVerificationKeys implements VerificationKeys {

    /** Plaid reports expiry only on a fetch, so an active key is re-checked this often. */
    static final Duration ACTIVE_KEY_TTL = Duration.ofHours(1);

    /** Unknown kids come from unauthenticated callers; cap how often they cost a Plaid call. */
    static final Duration UNKNOWN_KID_FETCH_INTERVAL = Duration.ofSeconds(10);

    private record Entry(VerificationKey key, Instant fetchedAt) {}

    private final PlaidClient client;
    private final Clock clock;
    private final ConcurrentHashMap<String, Entry> cache = new ConcurrentHashMap<>();
    private Instant lastUnknownFetch;

    PlaidVerificationKeys(PlaidClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    @Override
    public Optional<VerificationKey> byKid(String kid) {
        if (kid == null || kid.isBlank()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Entry cached = cache.get(kid);
        if (cached != null) {
            boolean stale =
                    cached.key().expiredAt() == null
                            && !cached.fetchedAt().plus(ACTIVE_KEY_TTL).isAfter(now);
            if (!stale) {
                return Optional.of(cached.key());
            }
            // On a Plaid blip keep serving the cached key rather than rejecting real webhooks.
            return Optional.of(fetchAndStore(kid, now).orElse(cached.key()));
        }
        // One unknown-kid fetch at a time. A lookup that waited here may find the key a webhook
        // sent a moment earlier just fetched, so check the cache again before the throttle.
        synchronized (this) {
            Entry fetched = cache.get(kid);
            if (fetched != null) {
                return Optional.of(fetched.key());
            }
            if (lastUnknownFetch != null
                    && now.isBefore(lastUnknownFetch.plus(UNKNOWN_KID_FETCH_INTERVAL))) {
                return Optional.empty();
            }
            lastUnknownFetch = now;
            return fetchAndStore(kid, now);
        }
    }

    private Optional<VerificationKey> fetchAndStore(String kid, Instant now) {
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
        cache.put(kid, new Entry(key, now));
        return Optional.of(key);
    }
}
