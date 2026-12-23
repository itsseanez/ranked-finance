package com.rankedfinance.auth;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Counts failed attempts per client and refuses a client with 10 failures in the last 15 minutes,
 * so invite tokens can't be guessed. A client is an IPv4 address, or an IPv6 /64 ({@link
 * #clientKey}). Kept in memory: a restart forgets, which is fine for a limit this short, and the
 * hosted version runs one instance.
 *
 * <p>Memory is bounded: at most {@value #MAX_CLIENTS} clients are tracked, each with at most 10
 * failures. Past the cap, the client seen least recently is forgotten (evicted), rather than
 * refusing new clients, so someone with many addresses can't lock everyone else out; they gain
 * nothing they couldn't get by rotating addresses anyway. Clients whose failures have all aged out
 * are swept at most once a minute.
 *
 * <p>One lock ({@code synchronized}) guards the map: each call does a few constant-time steps, so
 * requests barely wait on each other.
 */
@Component
public class AttemptLimiter {

    static final int MAX_FAILURES = 10;
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_CLIENTS = 10_000;
    private static final Duration SWEEP_EVERY = Duration.ofMinutes(1);

    private final Clock clock;
    private final int maxClients;
    // Ordered by when each client was last seen, oldest first (accessOrder = true moves an entry
    // to the end each time it's read or written); removeEldestEntry drops the first one once the
    // map is over the cap.
    private final LinkedHashMap<String, ArrayDeque<Instant>> failures;
    private Instant lastSweep = Instant.MIN;

    /** {@code @Autowired} picks this constructor for the bean; the other is for tests. */
    @Autowired
    AttemptLimiter(Clock clock) {
        this(clock, MAX_CLIENTS);
    }

    AttemptLimiter(Clock clock, int maxClients) {
        this.clock = clock;
        this.maxClients = maxClients;
        this.failures =
                new LinkedHashMap<>(16, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, ArrayDeque<Instant>> e) {
                        return size() > AttemptLimiter.this.maxClients;
                    }
                };
    }

    /**
     * The limiter's key for a client address: an IPv6 address by its /64 (one host usually has a
     * whole /64), anything else as given. Only parses literal addresses, so it never does a DNS
     * lookup.
     */
    public static String clientKey(String remoteAddress) {
        if (remoteAddress == null || remoteAddress.indexOf(':') < 0) {
            return remoteAddress;
        }
        try {
            InetAddress address = InetAddress.ofLiteral(remoteAddress);
            if (address instanceof Inet6Address) {
                byte[] bytes = address.getAddress();
                return HexFormat.of().formatHex(bytes, 0, 8) + "::/64";
            }
            // An IPv4-mapped IPv6 address comes back as IPv4.
            return address.getHostAddress();
        } catch (IllegalArgumentException e) {
            return remoteAddress;
        }
    }

    /** Whether this client may try again: fewer than 10 failures in the last 15 minutes. */
    public synchronized boolean allow(String key) {
        ArrayDeque<Instant> recent = failures.get(key);
        if (recent == null) {
            return true;
        }
        dropOld(recent, clock.instant());
        return recent.size() < MAX_FAILURES;
    }

    /** Records one failed attempt by this client. */
    public synchronized void fail(String key) {
        Instant now = clock.instant();
        sweepIfDue(now);
        ArrayDeque<Instant> recent = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        dropOld(recent, now);
        recent.addLast(now);
        // Only whether there are 10 matters, so no client keeps more.
        while (recent.size() > MAX_FAILURES) {
            recent.removeFirst();
        }
    }

    /** How many clients are tracked, for tests. */
    synchronized int trackedClients() {
        return failures.size();
    }

    private void sweepIfDue(Instant now) {
        if (lastSweep.plus(SWEEP_EVERY).isAfter(now)) {
            return;
        }
        lastSweep = now;
        failures.values()
                .removeIf(
                        recent -> {
                            dropOld(recent, now);
                            return recent.isEmpty();
                        });
    }

    private static void dropOld(ArrayDeque<Instant> recent, Instant now) {
        Instant cutoff = now.minus(WINDOW);
        while (!recent.isEmpty() && !recent.peekFirst().isAfter(cutoff)) {
            recent.removeFirst();
        }
    }
}
