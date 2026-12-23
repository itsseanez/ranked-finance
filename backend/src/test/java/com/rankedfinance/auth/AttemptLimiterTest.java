package com.rankedfinance.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

// Invite links are rate-limited (spec, Invites): 10 failures per client per 15 minutes.
class AttemptLimiterTest {

    private static final Instant START = Instant.parse("2026-12-23T10:00:00Z");

    @Test
    void limiterBlocksAfterTenFailures() {
        AttemptLimiter limiter = new AttemptLimiter(Clock.fixed(START, ZoneOffset.UTC));

        for (int i = 0; i < 10; i++) {
            assertThat(limiter.allow("10.0.0.1")).as("attempt %d", i + 1).isTrue();
            limiter.fail("10.0.0.1");
        }

        assertThat(limiter.allow("10.0.0.1")).isFalse();
        // Another client isn't affected.
        assertThat(limiter.allow("10.0.0.2")).isTrue();
    }

    @Test
    void failuresOlderThanFifteenMinutesStopCounting() {
        Instant[] now = {START};
        Clock clock =
                new Clock() {
                    @Override
                    public ZoneOffset getZone() {
                        return ZoneOffset.UTC;
                    }

                    @Override
                    public Clock withZone(java.time.ZoneId zone) {
                        return this;
                    }

                    @Override
                    public Instant instant() {
                        return now[0];
                    }
                };
        AttemptLimiter limiter = new AttemptLimiter(clock);
        for (int i = 0; i < 10; i++) {
            limiter.fail("10.0.0.1");
        }
        assertThat(limiter.allow("10.0.0.1")).isFalse();

        now[0] = START.plus(Duration.ofMinutes(15)).plusSeconds(1);

        assertThat(limiter.allow("10.0.0.1")).isTrue();
    }

    // Many source addresses can't grow the limiter without bound: past the cap, the client whose
    // failures are least recent is forgotten (evicted), so tracking stays bounded.
    @Test
    void capOnTrackedClientsHolds() {
        AttemptLimiter limiter = new AttemptLimiter(Clock.fixed(START, ZoneOffset.UTC), 100);
        for (int i = 0; i < 10; i++) {
            limiter.fail("10.0.0.1");
        }

        for (int i = 0; i < 1_000; i++) {
            limiter.fail("192.168.%d.%d".formatted(i / 256, i % 256));
        }

        assertThat(limiter.trackedClients()).isLessThanOrEqualTo(100);
        // The newest clients are still counted.
        for (int i = 0; i < 9; i++) {
            limiter.fail("192.168.3.231");
        }
        assertThat(limiter.allow("192.168.3.231")).isFalse();
    }

    // One IPv6 host usually has a whole /64; counting per address would let it rotate freely.
    @Test
    void ipv6AddressesInOneSlash64ShareALimit() {
        AttemptLimiter limiter = new AttemptLimiter(Clock.fixed(START, ZoneOffset.UTC));
        for (int i = 0; i < 10; i++) {
            limiter.fail(AttemptLimiter.clientKey("2001:db8:1:2::" + Integer.toHexString(i + 1)));
        }

        assertThat(limiter.allow(AttemptLimiter.clientKey("2001:db8:1:2:ffff:ffff:ffff:ffff")))
                .isFalse();
        assertThat(limiter.allow(AttemptLimiter.clientKey("2001:db8:1:3::1"))).isTrue();
        // IPv4 addresses (and IPv4-mapped IPv6) stay one per address.
        assertThat(AttemptLimiter.clientKey("10.0.0.1")).isEqualTo("10.0.0.1");
        assertThat(AttemptLimiter.clientKey("::ffff:10.0.0.1")).isEqualTo("10.0.0.1");
        assertThat(AttemptLimiter.clientKey("2001:db8:1:2::1"))
                .isEqualTo(AttemptLimiter.clientKey("2001:0db8:0001:0002:abcd::9"));
    }
}
