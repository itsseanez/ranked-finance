package com.rankedfinance.common;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The household the current thread is working in: set for a request by CurrentHouseholdFilter, and
 * for each household by a background job. HouseholdDataSource copies it onto every database
 * connection the thread borrows (Postgres setting {@code app.household_id}), which row-level
 * security reads (ADR 0030).
 *
 * <p>It's a {@code ThreadLocal}: one value per thread, the Java version of a per-request variable
 * (like Node's AsyncLocalStorage). Spring runs a request, and a {@code @Scheduled} job, on one
 * thread, so the value follows the work. Work handed to another thread (an executor) doesn't carry
 * it; set it again there.
 */
public final class HouseholdContext {

    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private HouseholdContext() {}

    /** Runs {@code work} in this household, then puts back whatever was there before. */
    public static void run(UUID householdId, Runnable work) {
        call(
                householdId,
                () -> {
                    work.run();
                    return null;
                });
    }

    /** Like {@link #run}, returning the work's result. */
    public static <T> T call(UUID householdId, Supplier<T> work) {
        if (householdId == null) {
            throw new IllegalArgumentException("householdId is required");
        }
        UUID previous = CURRENT.get();
        CURRENT.set(householdId);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    /** The household this thread is working in, if any. */
    public static Optional<UUID> current() {
        return Optional.ofNullable(CURRENT.get());
    }
}
