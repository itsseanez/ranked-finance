package com.rankedfinance.sync;

import java.time.Duration;
import java.util.Optional;

/** How long a failed sync job waits before its next try (ADR 0020). */
final class SyncBackoff {

    private SyncBackoff() {}

    /**
     * The wait after the {@code attempts}-th failure: 1 m, 5 m, 30 m, 2 h, then 6 h. Empty from the
     * eighth failure on, meaning give up.
     */
    static Optional<Duration> delayAfterFailure(int attempts) {
        return switch (attempts) {
            case 1 -> Optional.of(Duration.ofMinutes(1));
            case 2 -> Optional.of(Duration.ofMinutes(5));
            case 3 -> Optional.of(Duration.ofMinutes(30));
            case 4 -> Optional.of(Duration.ofHours(2));
            case 5, 6, 7 -> Optional.of(Duration.ofHours(6));
            default -> Optional.empty();
        };
    }
}
