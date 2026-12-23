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
}
