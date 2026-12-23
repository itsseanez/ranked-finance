package com.rankedfinance.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Counts failed attempts per client (for invites: per IP address) and refuses a client with 10
 * failures in the last 15 minutes, so invite tokens can't be guessed. Kept in memory: a restart
 * forgets, which is fine for a limit this short, and the hosted version runs one instance.
 * Successes don't count.
 */
@Component
public class AttemptLimiter {

    static final int MAX_FAILURES = 10;
    static final Duration WINDOW = Duration.ofMinutes(15);
    // Past this many clients, forget the ones with no recent failure, so memory stays bounded.
    private static final int PRUNE_ABOVE = 10_000;

    private final Clock clock;
    // ConcurrentHashMap is a map several request threads can use at once.
    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

    AttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    /** Whether this client may try again: fewer than 10 failures in the last 15 minutes. */
    public boolean allow(String key) {
        Deque<Instant> recent = failures.get(key);
        if (recent == null) {
            return true;
        }
        synchronized (recent) {
            dropOld(recent, clock.instant());
            return recent.size() < MAX_FAILURES;
        }
    }

    /** Records one failed attempt by this client. */
    public void fail(String key) {
        Instant now = clock.instant();
        if (failures.size() > PRUNE_ABOVE) {
            prune(now);
        }
        Deque<Instant> recent = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (recent) {
            dropOld(recent, now);
            recent.addLast(now);
        }
    }

    private void prune(Instant now) {
        failures.values()
                .removeIf(
                        recent -> {
                            synchronized (recent) {
                                dropOld(recent, now);
                                return recent.isEmpty();
                            }
                        });
    }

    private static void dropOld(Deque<Instant> recent, Instant now) {
        Instant cutoff = now.minus(WINDOW);
        while (!recent.isEmpty() && !recent.peekFirst().isAfter(cutoff)) {
            recent.removeFirst();
        }
    }
}
